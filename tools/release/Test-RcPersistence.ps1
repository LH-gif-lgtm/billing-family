# R12-07f: business persistence check for the isolated RC candidate (synthetic data only).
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
$sandbox = Join-Path $root "persistence-sandbox"
if (Test-Path $sandbox) { Remove-Item -Recurse -Force $sandbox }
New-Item -ItemType Directory -Force -Path $sandbox | Out-Null
& icacls $sandbox /inheritance:r /grant:r "$($env:USERDOMAIN)\$($env:USERNAME):(OI)(CI)F" | Out-Null
$env:LOCALAPPDATA = Join-Path $sandbox "LocalAppData"
$env:APPDATA = Join-Path $sandbox "AppData"
New-Item -ItemType Directory -Force -Path $env:LOCALAPPDATA, $env:APPDATA | Out-Null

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

Add "candidate=$app"
Add "sandbox=$sandbox"
$seed = Invoke-Cli @("seed-demo", "--force")
Add "seedExit=$($seed.Code)"
if ($seed.Code -ne 0) { Fail "seed-demo failed" }
$statsBefore = Get-Stats (Invoke-Cli @("stats")).Text
Add "statsAfterSeed=$(Format-Stats $statsBefore)"
if (-not $statsBefore.Contains('账单总数') -or $statsBefore['账单总数'] -le 0) { Fail "seed produced no bills" }

$proc = Start-Process -FilePath $exe.FullName -PassThru
$window = Wait-Window 30
Add "guiWindow=$(if ($window) { 'PASS' } else { 'FAIL' })"
if (-not $window) { Fail "GUI window not detected" }
else {
    Add "guiTitle=$($window.MainWindowTitle)"
    $window.CloseMainWindow() | Out-Null
    $deadline = (Get-Date).AddSeconds(15)
    while ((Get-Date) -lt $deadline) {
        if (-not (Get-Process BillingRC -ErrorAction SilentlyContinue)) { break }
        Start-Sleep -Milliseconds 400
    }
    Get-Process BillingRC -ErrorAction SilentlyContinue | Stop-Process -Force -ErrorAction SilentlyContinue
}
Start-Sleep -Seconds 2

$statsAfter = Get-Stats (Invoke-Cli @("stats")).Text
Add "statsAfterRestart=$(Format-Stats $statsAfter)"
$statsStable = (Format-Stats $statsBefore) -eq (Format-Stats $statsAfter)
Add "statsStable=$statsStable"
if (-not $statsStable) { Fail "stats changed after restart" }
$check = Invoke-Cli @("check")
Add "checkExit=$($check.Code)"
if ($check.Code -ne 0) { Fail "check failed after restart" }
$db = Get-ChildItem $env:LOCALAPPDATA -Recurse -Filter billing.db -ErrorAction SilentlyContinue |
    Select-Object -First 1
if ($db) {
    Add "database=$($db.FullName)"
    Add "databaseBytes=$($db.Length)"
} else {
    Fail "database file missing after restart"
}
Add "result=$(if ($failures.Count -eq 0) { 'CANDIDATE_PERSISTENCE_VERIFIED' } else { 'CANDIDATE_PERSISTENCE_FAILED' })"
Add "checkedAt=$(Get-Date -Format o)"
$report = Join-Path $root "PERSISTENCE_VERIFICATION.txt"
$lines | Set-Content -Encoding UTF8 $report
Write-Output "report=$report"
if ($failures.Count -gt 0) { exit 1 }
exit 0
