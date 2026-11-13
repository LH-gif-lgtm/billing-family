# R12-07e: app-image install/use/uninstall(reinstall) lifecycle simulation.
# This is NOT an MSI/EXE installer acceptance; installer remains NOT_VERIFIED without WiX.
param(
    [string]$CandidateRoot = "build/r12-rc",
    [string]$LifecycleRoot = "build/r12-lifecycle"
)
$ErrorActionPreference = "Stop"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
Set-Location $repo
$candidate = Join-Path $repo $CandidateRoot
$source = Get-ChildItem (Join-Path $candidate "app-image") -Recurse -Filter BillingRC.exe -ErrorAction SilentlyContinue |
    Select-Object -First 1
if (-not $source) { throw "BillingRC.exe not found; run Build-RcCandidate.ps1 first." }
$sourceDir = $source.Directory.FullName
$root = Join-Path $repo $LifecycleRoot
if ($root -notmatch [regex]::Escape((Join-Path $repo "build"))) {
    throw "LifecycleRoot must stay under the repository build directory."
}
if (Test-Path $root) { Remove-Item -Recurse -Force $root }
$program = Join-Path $root "program\Billing"
$data = Join-Path $root "user-data"
New-Item -ItemType Directory -Force -Path (Split-Path $program -Parent), $data | Out-Null
$email = "$($env:USERDOMAIN)\$($env:USERNAME)"
& icacls $data /inheritance:r /grant:r "${email}:(OI)(CI)F" | Out-Null
$env:LOCALAPPDATA = Join-Path $data "LocalAppData"
$env:APPDATA = Join-Path $data "AppData"
New-Item -ItemType Directory -Force -Path $env:LOCALAPPDATA, $env:APPDATA | Out-Null

$java = (Get-Command java -ErrorAction Stop).Source
$jar = Join-Path $program "app\billing.jar"
$lib = Join-Path $program "app\lib\*"
$exe = Join-Path $program "BillingRC.exe"
$dbFile = Join-Path $env:LOCALAPPDATA "Billing\data\billing.db"
$lines = [System.Collections.Generic.List[string]]::new()
$failures = [System.Collections.Generic.List[string]]::new()
function Add([string]$text) { $lines.Add($text) | Out-Null; Write-Output $text }
function Fail([string]$text) { $failures.Add($text) | Out-Null; Add "FAIL=$text" }

function Invoke-Cli([string[]]$cliArgs) {
    $output = & $java -cp "$jar;$lib" com.billing.cli.BillingCli @cliArgs 2>&1
    $code = $LASTEXITCODE
    return @{ Code = $code; Text = (($output | ForEach-Object { "$_" }) -join "`n") }
}

function Get-Stats([string]$text) {
    $map = [ordered]@{}
    foreach ($key in @('账户数量', '启用账户', '分类数量', '成员数量', '账单总数', '其中作废')) {
        if ($text -match ([regex]::Escape($key) + '\s*[:：]\s*(\d+)')) { $map[$key] = [int]$matches[1] }
    }
    return $map
}

function Format-Stats($stats) {
    return (($stats.GetEnumerator() | ForEach-Object { "$($_.Key)=$($_.Value)" }) -join ';')
}

function Compare-Stats($before, $after) {
    return ((Format-Stats $before) -eq (Format-Stats $after))
}

function Wait-Window([int]$seconds) {
    $deadline = (Get-Date).AddSeconds($seconds)
    while ((Get-Date) -lt $deadline) {
        $proc = Get-Process BillingRC -ErrorAction SilentlyContinue |
            Where-Object { $_.MainWindowHandle -ne [IntPtr]::Zero } | Select-Object -First 1
        if ($proc) {
            $titleDeadline = (Get-Date).AddSeconds(5)
            while ([string]::IsNullOrWhiteSpace($proc.MainWindowTitle) -and (Get-Date) -lt $titleDeadline) {
                Start-Sleep -Milliseconds 250
                $proc.Refresh()
            }
            return $proc
        }
        Start-Sleep -Milliseconds 300
    }
    return $null
}

function Start-And-Close([string]$step) {
    $proc = Start-Process -FilePath $exe -PassThru
    $window = Wait-Window 30
    Add "$step-window=$(if ($window) { 'PASS' } else { 'FAIL' })"
    if (-not $window) { Fail "$step GUI window not detected"; return }
    Add "$step-title=$($window.MainWindowTitle)"
    $window.CloseMainWindow() | Out-Null
    $deadline = (Get-Date).AddSeconds(15)
    while ((Get-Date) -lt $deadline) {
        if (-not (Get-Process BillingRC -ErrorAction SilentlyContinue)) { break }
        Start-Sleep -Milliseconds 400
    }
    Get-Process BillingRC -ErrorAction SilentlyContinue | Stop-Process -Force -ErrorAction SilentlyContinue
    Add "$step-exited=$([bool](-not (Get-Process BillingRC -ErrorAction SilentlyContinue)))"
}

# 1. install (portable copy; no registry/system changes)
Copy-Item $sourceDir $program -Recurse
Add "installCopy=PASS"
Add "program=$program"
if (-not (Test-Path $exe)) { Fail "installed launcher missing" }

# 2. seed and inspect
$seed = Invoke-Cli @("seed-demo", "--force")
Add "seedExit=$($seed.Code)"
if ($seed.Code -ne 0) { Fail "seed-demo failed: $($seed.Text)" }
$check = Invoke-Cli @("check")
Add "checkExit=$($check.Code)"
if ($check.Code -ne 0) { Fail "check failed: $($check.Text)" }
$statsBefore = Get-Stats (Invoke-Cli @("stats")).Text
Add "statsBeforeSeed=$(Format-Stats $statsBefore)"
if (-not $statsBefore.Contains('账单总数') -or $statsBefore['账单总数'] -le 0) { Fail "stats did not report bills" }

# 3. first run of the installed program
Start-And-Close "firstRun"
$statsAfterFirstRun = Get-Stats (Invoke-Cli @("stats")).Text
Add "statsStableAfterFirstRun=$(Compare-Stats $statsBefore $statsAfterFirstRun)"
if (-not (Compare-Stats $statsBefore $statsAfterFirstRun)) { Fail "business stats changed after first run" }

# 4. uninstall program files only, keep user data
Get-Process BillingRC -ErrorAction SilentlyContinue | Stop-Process -Force -ErrorAction SilentlyContinue
Start-Sleep -Seconds 2
$dbBefore = if (Test-Path $dbFile) { (Get-FileHash $dbFile -Algorithm SHA256).Hash } else { "none" }
Add "dataExistsBeforeUninstall=$([bool](Test-Path $dbFile))"
Remove-Item -Recurse -Force (Split-Path $program -Parent)
Add "programRemoved=$([bool](-not (Test-Path $program)))"
Add "dataPreservedAfterUninstall=$([bool](Test-Path $dbFile))"
if (-not (Test-Path $dbFile)) { Fail "uninstall deleted user data" }

# 5. reinstall and verify existing data is still readable
Copy-Item $sourceDir $program -Recurse
Add "reinstallCopy=PASS"
$statsAfterReinstall = Get-Stats (Invoke-Cli @("stats")).Text
Add "statsPreservedAfterReinstall=$(Compare-Stats $statsBefore $statsAfterReinstall)"
if (-not (Compare-Stats $statsBefore $statsAfterReinstall)) { Fail "business stats changed after reinstall" }
Start-And-Close "secondRun"
$dbAfter = if (Test-Path $dbFile) { (Get-FileHash $dbFile -Algorithm SHA256).Hash } else { "none" }
Add "databaseHashBefore=$dbBefore"
Add "databaseHashAfter=$dbAfter"
Add "databasePreserved=$($dbBefore -eq $dbAfter)"

Add "multiUser=NOT_VERIFIED (needs a second Windows user or elevated setup)"
Add "installer=NOT_VERIFIED (no WiX; this is an app-image copy simulation)"
Add "result=$(if ($failures.Count -eq 0) { 'APP_IMAGE_LIFECYCLE_TESTED' } else { 'APP_IMAGE_LIFECYCLE_FAILED' })"
Add "checkedAt=$(Get-Date -Format o)"
$report = Join-Path $root "LIFECYCLE_VERIFICATION.txt"
$lines | Set-Content -Encoding UTF8 $report
Write-Output "report=$report"
if ($failures.Count -gt 0) { exit 1 }
exit 0
