# Gate 0 evidence collector (read-only except its own output dir).
# Never elevates, never alters hooks, tests, ledger, or product data.
param(
    [string]$ProjectRoot = "",
    [string]$OutputDir = "build/gate0-evidence",
    [string]$MimosaCli = "",
    [switch]$RunR7Gate,
    [switch]$RunSymlinkProbe
)
$ErrorActionPreference = "Stop"
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
$repo = if ($ProjectRoot) { (Resolve-Path $ProjectRoot).Path } else { (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path }
Set-Location $repo
$root = Join-Path $repo $OutputDir
if ($root -notmatch [regex]::Escape((Join-Path $repo "build"))) {
    throw "OutputDir must stay under the repository build directory."
}
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
$out = Join-Path $root $stamp
New-Item -ItemType Directory -Force -Path $out | Out-Null
if (-not $MimosaCli) {
    $MimosaCli = Join-Path $env:USERPROFILE ".zcode\cli\plugins\cache\zcode-plugins-official\mimosa\1.0.3\payload\dist\cli.js"
}
$node = (Get-Command node -ErrorAction Stop).Source
$summary = [System.Collections.Generic.List[string]]::new()
function Add([string]$text) { $summary.Add($text) | Out-Null; Write-Output $text }
function Save-Command([string]$name, [string]$command, [string[]]$arguments) {
    $file = Join-Path $out ($name + ".txt")
    $previous = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        $output = & $command @arguments 2>&1
        $code = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $previous
    }
    ($output | ForEach-Object { "$_" }) | Set-Content -Encoding UTF8 $file
    Add "$name exit=$code file=$file"
    return $code
}

Add "collectedAt=$(Get-Date -Format o)"
Add "project=$repo"
Add "head=$(& git rev-parse HEAD)"
Add "branch=$(& git branch --show-current)"
$status = (& git status --short) -join "`n"
Add "worktreeEntries=$((& git status --short | Measure-Object).Count)"
$status | Set-Content -Encoding UTF8 (Join-Path $out "git-status.txt")

$jpackage = (Get-Command jpackage.exe -ErrorAction SilentlyContinue).Source
if (-not $jpackage) {
    $jpackage = Get-ChildItem "C:\Program Files\Java" -Directory -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -like "jdk-21*" } |
        ForEach-Object { Join-Path $_.FullName "bin\jpackage.exe" } |
        Where-Object { Test-Path $_ } | Select-Object -First 1
}
Add "jpackage=$(if ($jpackage) { (& $jpackage --version 2>&1) } else { 'NOT_FOUND' })"
foreach ($tool in @("candle.exe", "light.exe", "wix.exe")) {
    $found = Get-Command $tool -ErrorAction SilentlyContinue
    Add "$tool=$(if ($found) { $found.Source } else { 'NOT_FOUND' })"
}

if (Test-Path $MimosaCli) {
    Save-Command "mimosa-doctor" $node @($MimosaCli, "doctor", "--json") | Out-Null
    Save-Command "mimosa-semgrep-status" $node @($MimosaCli, "semgrep", "status", "--json") | Out-Null
    Save-Command "mimosa-mcp-status" $node @($MimosaCli, "mcp", "status", "--json") | Out-Null
    Save-Command "mimosa-git-gate-status" $node @($MimosaCli, "git-gate", "status", "--json") | Out-Null
    Save-Command "mimosa-project-status" $node @($MimosaCli, "status", "--project", $repo) | Out-Null
    Save-Command "mimosa-ledger-list" $node @($MimosaCli, "ledger", "list", "--project", $repo) | Out-Null
    Save-Command "mimosa-security-scan-list" $node @($MimosaCli, "security-scan", "list", "--project", $repo) | Out-Null
    $open = (& $node $MimosaCli ledger list --project $repo 2>&1) | Select-String " open "
    Add "mimosaOpenFindings=$($open.Count)"
    $open | Set-Content -Encoding UTF8 (Join-Path $out "mimosa-open-findings.txt")
} else {
    Add "mimosaCli=NOT_FOUND path=$MimosaCli"
}

if ($RunR7Gate) {
    $r7 = Join-Path $out "r7-gate-controls.txt"
    $previous = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        & $node (Join-Path $repo "tools\trade\R7GateTest.mjs") $MimosaCli *> $r7
        $r7Code = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $previous
    }
    Add "r7Gate exit=$r7Code file=$r7"
}

if ($RunSymlinkProbe) {
    $mvnLog = Join-Path $out "g02-symlink-nonadmin.txt"
    $previous = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        & mvn -o -B "-Dtest=com.billing.backup.BackupPathMigrationReconciliationTest#t12ExternalSymbolicLinkWithMatchingShaIsRejected+t12InternalSymbolicLinkWithMatchingShaIsRejected" test *> $mvnLog
        $mvnCode = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $previous
    }
    Add "g02SymlinkNonAdmin exit=$mvnCode file=$mvnLog"
    $report = Join-Path $repo "target\surefire-reports\com.billing.backup.BackupPathMigrationReconciliationTest.txt"
    if (Test-Path $report) {
        Copy-Item $report (Join-Path $out "g02-surefire.txt")
        $line = (Get-Content $report | Select-String "Tests run:").Line
        Add "g02Surefire=$line"
    }
}

Add "finishedAt=$(Get-Date -Format o)"
$summary | Set-Content -Encoding UTF8 (Join-Path $out "SUMMARY.txt")
Write-Output "evidenceDir=$out"
