# Validate the two G0-2 symlink test results after an administrator run.
# Does not execute tests, elevate, or modify them.
param(
    [Parameter(Mandatory = $true)][string]$SurefireXml,
    [string]$RunLog = "",
    [string]$OutputDir = "build\g02-symlink\accepted"
)
$ErrorActionPreference = "Stop"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
Set-Location $repo
$xml = (Resolve-Path $SurefireXml).Path
$out = Join-Path $repo $OutputDir
if ($out -notmatch [regex]::Escape((Join-Path $repo "build"))) {
    throw "OutputDir must stay under build."
}
New-Item -ItemType Directory -Force -Path $out | Out-Null
[xml]$doc = Get-Content $xml -Raw -Encoding UTF8
$suite = $doc.testsuite
$tests = [int]$suite.tests
$skipped = [int]$suite.skipped
$failures = [int]$suite.failures
$errors = [int]$suite.errors
$expected = @(
    "t12ExternalSymbolicLinkWithMatchingShaIsRejected",
    "t12InternalSymbolicLinkWithMatchingShaIsRejected"
)
$names = @($suite.testcase | ForEach-Object { $_.name })
$missing = $expected | Where-Object { $names -notcontains $_ }
$problems = [System.Collections.Generic.List[string]]::new()
if ($suite.name -ne "com.billing.backup.BackupPathMigrationReconciliationTest") {
    $problems.Add("unexpected test suite: $($suite.name)") | Out-Null
}
if ($tests -ne 2) { $problems.Add("expected 2 tests, got $tests") | Out-Null }
if ($skipped -ne 0) { $problems.Add("skipped=$skipped (must be 0)") | Out-Null }
if ($failures -ne 0) { $problems.Add("failures=$failures") | Out-Null }
if ($errors -ne 0) { $problems.Add("errors=$errors") | Out-Null }
if ($missing.Count -gt 0) { $problems.Add("missing test names: $($missing -join ',')") | Out-Null }
$logOk = $false
if ($RunLog) {
    $logPath = (Resolve-Path $RunLog).Path
    $logText = Get-Content $logPath -Raw -Encoding UTF8
    $logOk = $logText -match "BUILD SUCCESS"
    if (-not $logOk) { $problems.Add("run log has no BUILD SUCCESS") | Out-Null }
    if ($logText -match "Assumption failed") { $problems.Add("run log contains Assumption failed") | Out-Null }
}
$result = if ($problems.Count -eq 0) { "G02_PASS" } else { "G02_REJECTED" }
$lines = @(
    "surefire=$xml",
    "runLog=$RunLog",
    "suite=$($suite.name)",
    "tests=$tests skipped=$skipped failures=$failures errors=$errors",
    "testNames=$($names -join ',')",
    "buildSuccessInLog=$logOk",
    "result=$result"
)
$problems | ForEach-Object { $lines += "problem=$_" }
$lines += "checkedAt=$(Get-Date -Format o)"
$lines | Set-Content -Encoding UTF8 (Join-Path $out "G02_ACCEPTANCE.txt")
$lines | ForEach-Object { Write-Output $_ }
if ($result -ne "G02_PASS") { exit 1 }
exit 0
