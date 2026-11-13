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

# Provenance: ZIP must match its build record; packaged jar must match the candidate.
function Read-KeyValueFile([string]$path) {
    $map = @{}
    foreach ($line in Get-Content $path -Encoding UTF8) {
        if ($line -match '^([^=]+)=(.*)$') { $map[$matches[1].Trim()] = $matches[2].Trim() }
    }
    return $map
}
$statusPath = Join-Path $repo "build\r12-portable\PORTABLE_STATUS.txt"
if (-not (Test-Path $statusPath)) { Fail "PORTABLE_STATUS.txt missing" } else {
    $status = Read-KeyValueFile $statusPath
    $actualZipSha = (Get-FileHash $zip -Algorithm SHA256).Hash.ToLower()
    Add "zipRecordedVersion=$($status['version']) zipRecordedBytes=$($status['bytes'])"
    Add "zipRecordedSha256=$($status['sha256'])"
    if ($status['sha256'] -ne $actualZipSha) { Fail "ZIP sha256 does not match PORTABLE_STATUS" }
    if ([int]$status['bytes'] -ne (Get-Item $zip).Length) { Fail "ZIP bytes do not match PORTABLE_STATUS" }
    if ($status['version'] -ne "2.1.0") { Fail "unexpected ZIP version: $($status['version'])" }
}
$manifestPath = Join-Path $repo "build\r12-rc\MANIFEST.txt"
$candidateJar = Join-Path $repo "build\r12-rc\input\billing.jar"
if (-not (Test-Path $manifestPath) -or -not (Test-Path $candidateJar)) {
    Fail "candidate manifest/input jar missing"
} else {
    $manifest = Read-KeyValueFile $manifestPath
    $candidateJarSha = (Get-FileHash $candidateJar -Algorithm SHA256).Hash.ToLower()
    $packagedJarSha = (Get-FileHash $a.Jar -Algorithm SHA256).Hash.ToLower()
    Add "candidateJarSha256=$candidateJarSha packagedJarSha256=$packagedJarSha"
    if ($manifest['inputJarSha256'] -ne $candidateJarSha) { Fail "candidate input jar changed" }
    if ($packagedJarSha -ne $candidateJarSha) { Fail "packaged jar does not match candidate input jar" }
}
$guide = Join-Path $a.App "USER_GUIDE.md"
Add "portableUserGuide=$([bool](Test-Path $guide))"
if (-not (Test-Path $guide)) { Fail "USER_GUIDE.md missing from portable ZIP" }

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

# A2: same-version portable replacement (upgrade-shape), same data sandbox.
# This proves replacing the application directory does not move or lose data.
$a2Dir = Join-Path $root "A2"
Expand-Archive -Path $zip -DestinationPath $a2Dir
$a2 = @{ Name = "A2"; App = (Join-Path $a2Dir "BillingRC"); Data = $a.Data;
    Jar = (Join-Path $a2Dir "BillingRC\app\billing.jar");
    Lib = (Join-Path $a2Dir "BillingRC\app\lib\*");
    Exe = (Join-Path $a2Dir "BillingRC\BillingRC.exe") }
Set-Sandbox $a
$wA2 = Start-Gui $a2
Add "A2.replacementWindow=$(if ($wA2) { 'PASS' } else { 'FAIL' })"
Add "A2.replacementTitle=$($wA2.MainWindowTitle)"
if (-not $wA2) { Fail "A2 replacement window missing" }
Stop-Gui $wA2
$a2Check = Invoke-BillingCli $a2 @("check")
Add "A2.checkExit=$($a2Check.Code)"
if ($a2Check.Code -ne 0) { Fail "A2 check failed after replacement" }
$a2Stats = Stats((Invoke-BillingCli $a2 @("stats")).Text)
Add "A2.statsAfterReplacement=$a2Stats"
if ($a2Stats -ne $aStats) { Fail "A2 stats changed after replacement" }
$a2Backup = Invoke-BillingCli $a2 @("backup")
Add "A2.backupExit=$($a2Backup.Code)"
if ($a2Backup.Code -ne 0) { Fail "A2 backup failed after replacement" }
$programDb = Join-Path $a2.App "data\billing.db"
Add "A2.programDirDatabase=$([bool](Test-Path $programDb))"
if (Test-Path $programDb) { Fail "A2 wrote a database into the program directory" }

# Portable functional export smoke: same packaged jar, sandbox ledger, read-only CSV.
$exportSmokeScript = Join-Path $repo "tools\acceptance\Test-PortableExportSmoke.ps1"
$exportOut = & powershell -NoProfile -ExecutionPolicy Bypass -File $exportSmokeScript `
    -Deployment (Join-Path $root "A") 2>&1
$exportCode = $LASTEXITCODE
$exportLine = ($exportOut | Where-Object { "$_" -match "EXPORT_OK" } | Select-Object -First 1)
Add "A.exportExit=$exportCode"
Add "A.exportResult=$exportLine"
if ($exportCode -ne 0 -or -not $exportLine -or
    $exportLine -notmatch "rows=144" -or
    $exportLine -notmatch "bom=true" -or
    $exportLine -notmatch "header=true") {
    Fail "A portable CSV export smoke failed"
}

# Corrupt live DB must fail closed, preserve the file, and recover from a known-good copy.
$liveDb = Join-Path $a.Data "LocalAppData\Billing\data\billing.db"
$goodDb = "$liveDb.good"
Copy-Item -LiteralPath $liveDb -Destination $goodDb -Force
$dbSizeBefore = (Get-Item $liveDb).Length
foreach ($suffix in @("-wal", "-shm")) {
    $side = $liveDb + $suffix
    if (Test-Path $side) { Remove-Item -Force $side }
}
$stream = [IO.File]::Open($liveDb, [IO.FileMode]::Open, [IO.FileAccess]::ReadWrite, [IO.FileShare]::None)
try {
    $bytes = New-Object byte[] 4096
    for ($i = 0; $i -lt $bytes.Length; $i++) { $bytes[$i] = 0xFF }
    $stream.Position = 0
    $stream.Write($bytes, 0, $bytes.Length)
    $stream.Flush()
} finally {
    $stream.Close()
}
$badDb = Invoke-BillingCli $a @("stats")
Add "A.corruptLiveDbExit=$($badDb.Code)"
Add "A.corruptLiveDbMessage=$(($badDb.Text -split "`n" | Where-Object { $_ -match '执行失败|无法打开数据库|损坏' } | Select-Object -First 1))"
if ($badDb.Code -eq 0) { Fail "A corrupt live database was accepted" }
if ($badDb.Text -notmatch "执行失败|无法打开数据库|损坏") { Fail "A corrupt live database did not fail with a user message" }
if (-not (Test-Path $liveDb)) { Fail "A corrupt live database file was deleted" }
$dbSizeAfter = (Get-Item $liveDb).Length
Add "A.corruptLiveDbSizeBefore=$dbSizeBefore sizeAfter=$dbSizeAfter"
if ($dbSizeBefore -ne $dbSizeAfter) { Fail "A corrupt live database file was modified by the failed open" }
Copy-Item -LiteralPath $goodDb -Destination $liveDb -Force
foreach ($suffix in @("-wal", "-shm")) {
    $side = $liveDb + $suffix
    if (Test-Path $side) { Remove-Item -Force $side }
}
Remove-Item -Force $goodDb
$recoveredDbCheck = Invoke-BillingCli $a @("check")
Add "A.recoveredFromCorruptDbCheckExit=$($recoveredDbCheck.Code)"
$recoveredDbStats = Stats((Invoke-BillingCli $a @("stats")).Text)
Add "A.recoveredFromCorruptDbStats=$recoveredDbStats"
if ($recoveredDbCheck.Code -ne 0 -or $recoveredDbStats -ne $aStats) {
    Fail "A did not recover from the corrupt live database"
}

# Corrupt config must fail closed and must not fall back to the program directory.
$cfg = Join-Path $a.Data "LocalAppData\Billing\config\app.properties"
$cfgOriginal = [IO.File]::ReadAllText($cfg)
$outside = Join-Path $root "outside-data"
[IO.File]::WriteAllText($cfg, "data.dir = $outside" + [Environment]::NewLine,
    (New-Object Text.UTF8Encoding($false)))
$badRun = Invoke-BillingCli $a @("stats")
Add "A.badConfigExit=$($badRun.Code)"
Add "A.badConfigMessage=$(($badRun.Text -split "`n" | Where-Object { $_ -match '数据隔离检查失败|必须位于' } | Select-Object -First 1))"
if ($badRun.Code -eq 0) { Fail "A corrupt data.dir was accepted" }
if ($badRun.Text -notmatch "数据隔离检查失败|必须位于") { Fail "A corrupt data.dir did not fail closed" }
if (Test-Path (Join-Path $outside "billing.db")) { Fail "A fell back to an outside data directory" }
[IO.File]::WriteAllText($cfg, $cfgOriginal, (New-Object Text.UTF8Encoding($false)))
$recovered = Invoke-BillingCli $a @("stats")
Add "A.recoveredExit=$($recovered.Code)"
$recoveredStats = Stats($recovered.Text)
Add "A.recoveredStats=$recoveredStats"
if ($recovered.Code -ne 0 -or $recoveredStats -ne $aStats) {
    Fail "A did not recover after restoring config"
}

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
