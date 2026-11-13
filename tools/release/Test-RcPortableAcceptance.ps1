# Portable ZIP acceptance: two independent deployments, isolated data roots.
# Never touches the real %LOCALAPPDATA%\Billing.
param(
    [string]$ZipPath = "build\r12-portable\BillingRC-2.1.0-portable.zip",
    [string]$WorkRoot = "build\portable-accept"
)
$ErrorActionPreference = "Stop"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
Set-Location $repo
$zip = (Resolve-Path $ZipPath).Path
$root = Join-Path $repo $WorkRoot
if ($root -notmatch [regex]::Escape((Join-Path $repo "build"))) {
    throw "WorkRoot must stay under build."
}
if (Test-Path $root) { Remove-Item -Recurse -Force $root }
New-Item -ItemType Directory -Force -Path $root | Out-Null
$lines = [System.Collections.Generic.List[string]]::new()
$failures = [System.Collections.Generic.List[string]]::new()
function Add([string]$text) { $lines.Add($text) | Out-Null; Write-Output $text }
function Fail([string]$text) { $failures.Add($text) | Out-Null; Add "FAIL=$text" }

function Install-Deployment([string]$name) {
    $dir = Join-Path $root $name
    Expand-Archive -Path $zip -DestinationPath $dir
    $app = Join-Path $dir "BillingRC"
    $data = Join-Path $dir "data"
    New-Item -ItemType Directory -Force -Path $data | Out-Null
    & icacls $data /inheritance:r /grant:r "$($env:USERDOMAIN)\$($env:USERNAME):(OI)(CI)F" | Out-Null
    return @{ Name = $name; App = $app; Data = $data;
        Jar = (Join-Path $app "app\billing.jar"); Lib = (Join-Path $app "app\lib\*");
        Exe = (Join-Path $app "BillingRC.exe") }
}
function Set-Sandbox($deployment) {
    $env:LOCALAPPDATA = Join-Path $deployment.Data "LocalAppData"
    $env:APPDATA = Join-Path $deployment.Data "AppData"
    New-Item -ItemType Directory -Force -Path $env:LOCALAPPDATA, $env:APPDATA | Out-Null
}
function Invoke-BillingCli($deployment, [string[]]$cliArgs) {
    $out = & $java -cp "$($deployment.Jar);$($deployment.Lib)" com.billing.cli.BillingCli @cliArgs 2>&1
    return @{ Code = $LASTEXITCODE; Text = (($out | ForEach-Object { "$_" }) -join "`n") }
}
function Stats([string]$text) {
    $map = [ordered]@{}
    foreach ($key in @('账户数量', '启用账户', '分类数量', '成员数量', '账单总数', '其中作废')) {
        if ($text -match ([regex]::Escape($key) + '\s*[:：]\s*(\d+)')) { $map[$key] = [int]$matches[1] }
    }
    return (($map.GetEnumerator() | ForEach-Object { "$($_.Key)=$($_.Value)" }) -join ';')
}
function Start-Gui($deployment) {
    $proc = Start-Process -FilePath $deployment.Exe -PassThru
    $deadline = (Get-Date).AddSeconds(30)
    $window = $null
    while ((Get-Date) -lt $deadline) {
        $window = Get-Process BillingRC -ErrorAction SilentlyContinue |
            Where-Object { $_.MainWindowHandle -ne [IntPtr]::Zero } | Select-Object -First 1
        if ($window) {
            $titleDeadline = (Get-Date).AddSeconds(5)
            while ([string]::IsNullOrWhiteSpace($window.MainWindowTitle) -and (Get-Date) -lt $titleDeadline) {
                Start-Sleep -Milliseconds 250
                $window.Refresh()
            }
            break
        }
        Start-Sleep -Milliseconds 300
    }
    return $window
}
function Stop-Gui($window) {
    if ($window) { $window.CloseMainWindow() | Out-Null }
    Start-Sleep -Seconds 4
    Get-Process BillingRC -ErrorAction SilentlyContinue | Stop-Process -Force -ErrorAction SilentlyContinue
}
function Restore-Cli($deployment, [string]$fileName) {
    $input = Join-Path $deployment.Data "restore-input.txt"
    [IO.File]::WriteAllText($input, "恢复", (New-Object Text.UTF8Encoding($false)))
    $out = Join-Path $deployment.Data "restore-out.txt"
    $err = Join-Path $deployment.Data "restore-err.txt"
    $p = Start-Process -FilePath $java -ArgumentList @("-cp", "$($deployment.Jar);$($deployment.Lib)",
        "com.billing.cli.BillingCli", "restore", $fileName) -RedirectStandardInput $input `
        -RedirectStandardOutput $out -RedirectStandardError $err -PassThru -Wait
    return @{ Code = $p.ExitCode; Text = (Get-Content $out -Raw -ErrorAction SilentlyContinue) }
}

$java = (Get-Command java -ErrorAction Stop).Source
$real = Join-Path $env:LOCALAPPDATA "Billing\data\billing.db"
$realMeta = if (Test-Path $real) { (Get-Item $real).LastWriteTimeUtc } else { $null }
Add "zip=$zip"
Add "zipSha256=$((Get-FileHash $zip -Algorithm SHA256).Hash.ToLower())"
Add "realLedgerPresent=$([bool]$realMeta)"

$a = Install-Deployment "A"
$b = Install-Deployment "B"
Add "deploymentA=$($a.App)"
Add "deploymentB=$($b.App)"

# B starts empty and independent.
Set-Sandbox $b
$bStat = Invoke-BillingCli $b @("stats")
Add "B.statsExit=$($bStat.Code)"
$bEmpty = Stats($bStat.Text)
Add "B.statsBeforeSeed=$bEmpty"
if ($bEmpty -notmatch "账单总数=0") { Fail "B should start with zero bills" }

# A: first login window, synthetic business data, restart, backup/restore.
Set-Sandbox $a
$w = Start-Gui $a
Add "A.firstLoginWindow=$(if ($w) { 'PASS' } else { 'FAIL' })"
Add "A.firstLoginTitle=$($w.MainWindowTitle)"
if (-not $w) { Fail "A first login window missing" }
Stop-Gui $w
$seed = Invoke-BillingCli $a @("seed-demo", "--force")
Add "A.seedExit=$($seed.Code)"
if ($seed.Code -ne 0) { Fail "A seed failed" }
$aStats = Stats((Invoke-BillingCli $a @("stats")).Text)
Add "A.statsAfterSeed=$aStats"
if ($aStats -notmatch "账单总数=145") { Fail "A seed did not produce 145 bills" }
$aCheck = Invoke-BillingCli $a @("check")
Add "A.checkExit=$($aCheck.Code)"
if ($aCheck.Code -ne 0) { Fail "A check failed" }
$w2 = Start-Gui $a
Add "A.restartWindow=$(if ($w2) { 'PASS' } else { 'FAIL' })"
Stop-Gui $w2
$aRestart = Stats((Invoke-BillingCli $a @("stats")).Text)
Add "A.statsAfterRestart=$aRestart"
if ($aStats -ne $aRestart) { Fail "A stats changed after restart" }
$backup = Invoke-BillingCli $a @("backup")
Add "A.backupExit=$($backup.Code)"
if ($backup.Code -ne 0) { Fail "A backup failed" }
$backupDir = Join-Path $a.Data "LocalAppData\Billing\backup"
$backupFile = Get-ChildItem $backupDir -Filter "backup_*.db" -ErrorAction SilentlyContinue |
    Sort-Object LastWriteTime -Descending | Select-Object -First 1
if (-not $backupFile) { Fail "A backup file missing" } else {
    Add "A.backupFile=$($backupFile.Name)"
    $restore = Restore-Cli $a $backupFile.Name
    Add "A.restoreExit=$($restore.Code)"
    if ($restore.Code -ne 0) { Fail "A restore failed" }
    $aAfterRestore = Stats((Invoke-BillingCli $a @("stats")).Text)
    Add "A.statsAfterRestore=$aAfterRestore"
    if ($aAfterRestore -ne $aStats) { Fail "A stats changed after restore" }
}

# A and B use different databases; B cannot see A records.
$aDb = Join-Path $a.Data "LocalAppData\Billing\data\billing.db"
$bDb = Join-Path $b.Data "LocalAppData\Billing\data\billing.db"
Add "A.database=$aDb"
Add "B.database=$bDb"
Add "A.dbExists=$([bool](Test-Path $aDb))"
Add "B.dbExists=$([bool](Test-Path $bDb))"
Add "A.dbHash=$((Get-FileHash $aDb -Algorithm SHA256).Hash.ToLower())"
Add "B.dbHash=$((Get-FileHash $bDb -Algorithm SHA256).Hash.ToLower())"
if ((Get-FileHash $aDb -Algorithm SHA256).Hash -eq (Get-FileHash $bDb -Algorithm SHA256).Hash) {
    Fail "A and B databases must differ"
}
Set-Sandbox $b
$bAfter = Stats((Invoke-BillingCli $b @("stats")).Text)
Add "B.statsAfterA=$($bAfter)"
if ($bAfter -notmatch "账单总数=0") { Fail "B must not see A business records" }

# Real ledger metadata must remain untouched.
$realMetaAfter = if (Test-Path $real) { (Get-Item $real).LastWriteTimeUtc } else { $null }
Add "realLedgerMetadataUnchanged=$($realMeta -eq $realMetaAfter)"
if ($realMeta -ne $realMetaAfter) { Fail "real ledger metadata changed" }

Add "result=$(if ($failures.Count -eq 0) { 'PORTABLE_DEPLOYMENT_VERIFIED' } else { 'PORTABLE_DEPLOYMENT_FAILED' })"
Add "checkedAt=$(Get-Date -Format o)"
$report = Join-Path $root "PORTABLE_ACCEPTANCE.txt"
$lines | Set-Content -Encoding UTF8 $report
Write-Output "report=$report"
if ($failures.Count -gt 0) { exit 1 }
exit 0
