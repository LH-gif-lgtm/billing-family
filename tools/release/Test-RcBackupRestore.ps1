# R12-07g: candidate-level backup/restore safety check (synthetic data only).
param(
    [string]$CandidateRoot = "build/r12-rc"
)
$ErrorActionPreference = "Stop"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
Set-Location $repo
$root = Join-Path $repo $CandidateRoot
$exe = Get-ChildItem (Join-Path $root "app-image") -Recurse -Filter BillingRC.exe -ErrorAction SilentlyContinue |
    Select-Object -First 1
if (-not $exe) { throw "BillingRC.exe not found; build the candidate first." }
$app = $exe.Directory.FullName
$jar = Join-Path $app "app\billing.jar"
$lib = Join-Path $app "app\lib\*"
$java = (Get-Command java -ErrorAction Stop).Source
$sandbox = Join-Path $root "backup-sandbox"
if (Test-Path $sandbox) { Remove-Item -Recurse -Force $sandbox }
New-Item -ItemType Directory -Force -Path $sandbox | Out-Null
& icacls $sandbox /inheritance:r /grant:r "$($env:USERDOMAIN)\$($env:USERNAME):(OI)(CI)F" | Out-Null
$env:LOCALAPPDATA = Join-Path $sandbox "LocalAppData"
$env:APPDATA = Join-Path $sandbox "AppData"
New-Item -ItemType Directory -Force -Path $env:LOCALAPPDATA, $env:APPDATA | Out-Null
$backupDir = Join-Path $env:LOCALAPPDATA "Billing\backup"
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
function Invoke-Restore([string]$fileName, [string]$confirmation) {
    $input = Join-Path $sandbox "restore-input.txt"
    [IO.File]::WriteAllText($input, $confirmation, (New-Object Text.UTF8Encoding($false)))
    $out = Join-Path $sandbox "restore-out.txt"
    $err = Join-Path $sandbox "restore-err.txt"
    $cliArgs = @("-cp", "$jar;$lib", "com.billing.cli.BillingCli", "restore", $fileName)
    $process = Start-Process -FilePath $java -ArgumentList $cliArgs -RedirectStandardInput $input `
        -RedirectStandardOutput $out -RedirectStandardError $err -PassThru -Wait
    $text = if (Test-Path $out) { (Get-Content $out -Raw) } else { "" }
    return @{ Code = $process.ExitCode; Text = $text }
}

Add "candidate=$app"
Add "sandbox=$sandbox"
$seed = Invoke-Cli @("seed-demo", "--force")
Add "seedExit=$($seed.Code)"
if ($seed.Code -ne 0) { Fail "seed-demo failed" }
$statsBefore = Get-Stats (Invoke-Cli @("stats")).Text
Add "statsBefore=$(Format-Stats $statsBefore)"
if (-not $statsBefore.Contains('账单总数') -or $statsBefore['账单总数'] -le 0) { Fail "seed produced no bills" }

$backup = Invoke-Cli @("backup")
Add "backupExit=$($backup.Code)"
if ($backup.Code -ne 0) { Fail "backup command failed: $($backup.Text)" }
$backupFile = Get-ChildItem $backupDir -Filter "backup_*.db" -ErrorAction SilentlyContinue |
    Sort-Object LastWriteTime -Descending | Select-Object -First 1
if (-not $backupFile) {
    Fail "backup file missing"
} else {
    Add "backupFile=$($backupFile.Name)"
    Add "backupBytes=$($backupFile.Length)"
    $goodCopy = Join-Path $sandbox "good-backup.db"
    Copy-Item $backupFile.FullName $goodCopy
    [IO.File]::WriteAllBytes($backupFile.FullName, (New-Object byte[] 4096))
    $corrupt = Invoke-Restore $backupFile.Name "恢复"
    Add "corruptRestoreExit=$($corrupt.Code)"
    Add "corruptRestoreRejected=$($corrupt.Code -ne 0)"
    if ($corrupt.Code -eq 0) { Fail "corrupt backup was accepted" }
    $statsAfterCorrupt = Get-Stats (Invoke-Cli @("stats")).Text
    Add "statsAfterCorrupt=$(Format-Stats $statsAfterCorrupt)"
    if ((Format-Stats $statsBefore) -ne (Format-Stats $statsAfterCorrupt)) {
        Fail "corrupt restore changed the ledger"
    }
    $checkAfterCorrupt = Invoke-Cli @("check")
    Add "checkAfterCorruptExit=$($checkAfterCorrupt.Code)"
    if ($checkAfterCorrupt.Code -ne 0) { Fail "check failed after corrupt restore rejection" }

    Copy-Item $goodCopy $backupFile.FullName -Force
    $restore = Invoke-Restore $backupFile.Name "恢复"
    Add "restoreExit=$($restore.Code)"
    if ($restore.Code -ne 0) { Fail "valid restore failed: $($restore.Text)" }
    $statsAfter = Get-Stats (Invoke-Cli @("stats")).Text
    Add "statsAfterRestore=$(Format-Stats $statsAfter)"
    $stable = (Format-Stats $statsBefore) -eq (Format-Stats $statsAfter)
    Add "statsStableAfterRestore=$stable"
    if (-not $stable) { Fail "stats changed after valid restore" }
    $check = Invoke-Cli @("check")
    Add "checkExit=$($check.Code)"
    if ($check.Code -ne 0) { Fail "check failed after valid restore" }
    Add "databaseBytes=$((Get-Item $dbFile).Length)"
}

Add "result=$(if ($failures.Count -eq 0) { 'CANDIDATE_BACKUP_RESTORE_TESTED' } else { 'CANDIDATE_BACKUP_RESTORE_FAILED' })"
Add "checkedAt=$(Get-Date -Format o)"
$report = Join-Path $root "BACKUP_RESTORE_VERIFICATION.txt"
$lines | Set-Content -Encoding UTF8 $report
Write-Output "report=$report"
if ($failures.Count -gt 0) { exit 1 }
exit 0
