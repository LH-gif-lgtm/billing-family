# Validate the two G0-2 symlink test results after an administrator run.
# Does not execute tests, elevate, or modify them.
param(
    [Parameter(Mandatory = $true)][string]$SurefireXml,
    [Parameter(Mandatory = $true)][string]$RunLog,
    [string]$MavenLog = "",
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
$logElevated = $false
$logPrivilege = $false
$runLogSummary = $false
$mavenBuildSuccess = $false
$mavenSummary = $false
if ($RunLog) {
    $logPath = (Resolve-Path $RunLog).Path
    $logText = Get-Content $logPath -Raw -Encoding UTF8

    $logElevated = $logText -match "(?im)^\s*elevated\s*=\s*True\b"
    $logPrivilege = $logText -match "(?im)^\s*privilegePresent\s*=\s*True\b.*privilegeEnabled\s*=\s*True\b"
    if (-not ($logElevated -or $logPrivilege)) {
        $problems.Add("run log does not prove elevated=True or privilegePresent/Enabled=True") | Out-Null
    }

    $mavenExitMatch = [regex]::Match($logText, "(?im)^\s*mavenExit\s*=\s*(\d+)\s*$")
    if ($mavenExitMatch.Success -and $mavenExitMatch.Groups[1].Value -ne "0") {
        $problems.Add("run log mavenExit=$($mavenExitMatch.Groups[1].Value)") | Out-Null
    }
    if (-not $MavenLog -and -not $mavenExitMatch.Success) {
        $problems.Add("run log has no mavenExit=0 and no MavenLog was supplied") | Out-Null
    }

    $runLogSummary = $logText -match "Tests run:\s*2,\s*Failures:\s*0,\s*Errors:\s*0,\s*Skipped:\s*0"
    if ($logText -match "Assumption failed") { $problems.Add("run log contains Assumption failed") | Out-Null }
    if ($logText -match "Skipped:\s*[1-9]") {
        $problems.Add("run log contains a non-zero skipped count") | Out-Null
    }
}
if ($MavenLog) {
    $mavenLogPath = (Resolve-Path $MavenLog).Path
    $mavenText = Get-Content $mavenLogPath -Raw -Encoding UTF8
    $mavenBuildSuccess = $mavenText -match "BUILD SUCCESS"
    $mavenSummary = $mavenText -match "Tests run:\s*2,\s*Failures:\s*0,\s*Errors:\s*0,\s*Skipped:\s*0"
    if (-not $mavenBuildSuccess) { $problems.Add("Maven log has no BUILD SUCCESS") | Out-Null }
    if ($mavenText -match "Assumption failed") { $problems.Add("Maven log contains Assumption failed") | Out-Null }
    if (-not $mavenSummary) {
        $problems.Add("Maven log lacks 'Tests run: 2, Failures: 0, Errors: 0, Skipped: 0'") | Out-Null
    }
    if ($mavenText -match "Skipped:\s*[1-9]") {
        $problems.Add("Maven log contains a non-zero skipped count") | Out-Null
    }
} else {
    if ($RunLog -and -not $runLogSummary) {
        $problems.Add("run log lacks 'Tests run: 2, Failures: 0, Errors: 0, Skipped: 0' and no MavenLog was supplied") | Out-Null
    }
    if ($RunLog -and $logText -notmatch "BUILD SUCCESS") {
        $problems.Add("run log has no BUILD SUCCESS and no MavenLog was supplied") | Out-Null
    }
}
$logSurefireZeroSkip = $runLogSummary -or $mavenSummary
$result = if ($problems.Count -eq 0) { "G02_PASS" } else { "G02_REJECTED" }
$lines = @(
    "surefire=$xml",
    "runLog=$RunLog",
    "mavenLog=$MavenLog",
    "suite=$($suite.name)",
    "tests=$tests skipped=$skipped failures=$failures errors=$errors",
    "testNames=$($names -join ',')",
    "logElevated=$logElevated logPrivilege=$logPrivilege logSurefireZeroSkip=$logSurefireZeroSkip",
    "mavenBuildSuccess=$mavenBuildSuccess mavenSummaryZeroSkip=$mavenSummary",
    "result=$result"
)
$problems | ForEach-Object { $lines += "problem=$_" }
$lines += "checkedAt=$(Get-Date -Format o)"
$lines | Set-Content -Encoding UTF8 (Join-Path $out "G02_ACCEPTANCE.txt")
$lines | ForEach-Object { Write-Output $_ }
if ($result -ne "G02_PASS") { exit 1 }
exit 0
