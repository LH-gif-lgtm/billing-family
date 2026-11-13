param(
    [string]$WorkRoot = "build\security-acceptance"
)
$ErrorActionPreference = "Stop"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
Set-Location $repo
$root = Join-Path $repo $WorkRoot
if ($root -notmatch [regex]::Escape((Join-Path $repo "build"))) { throw "WorkRoot must stay under build." }
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
$runDir = Join-Path $root $stamp
New-Item -ItemType Directory -Force -Path $runDir | Out-Null
$lines = [System.Collections.Generic.List[string]]::new()
$failures = [System.Collections.Generic.List[string]]::new()
function Add([string]$text) { $lines.Add($text) | Out-Null; Write-Output $text }
function Fail([string]$text) { $failures.Add($text) | Out-Null; Add "FAIL=$text" }
function Invoke-Maven {
    param([string[]]$MvnArgs, [string]$OutFile)
    $old = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    & $mvn @MvnArgs 2>&1 | Out-File -FilePath $OutFile -Encoding UTF8
    $code = $LASTEXITCODE
    $ErrorActionPreference = $old
    return $code
}
function Read-Surefire {
    param([string]$Dir, [string[]]$ClassNames)
    $result = [ordered]@{ tests = 0; skipped = 0; failures = 0; errors = 0; missing = @() }
    foreach ($name in $ClassNames) {
        $file = Join-Path $Dir ("TEST-" + $name + ".xml")
        if (-not (Test-Path $file)) { $result.missing += $name; continue }
        [xml]$doc = Get-Content $file -Raw -Encoding UTF8
        $suite = $doc.testsuite
        $result.tests += [int]$suite.tests
        $result.skipped += [int]$suite.skipped
        $result.failures += [int]$suite.failures
        $result.errors += [int]$suite.errors
    }
    return [pscustomobject]$result
}
function HookFingerprint {
    $hook = Join-Path $repo ".git\hooks\pre-commit"
    if (-not (Test-Path $hook)) { return "ABSENT" }
    return (Get-FileHash $hook -Algorithm SHA256).Hash.ToLower()
}
function Invoke-NodeScript([string]$script, [string]$log) {
    $old = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    & node $script 2>&1 | Out-File -FilePath $log -Encoding UTF8
    $code = $LASTEXITCODE
    $ErrorActionPreference = $old
    return $code
}

Add "suite=billing-security-acceptance"
Add "generatedAt=$(Get-Date -Format o)"
Add "head=$((& git rev-parse HEAD).Trim())"
Add "notice=Independent of Mimosa; NOT G0_PASS; proposal approval pending."
$hookBefore = HookFingerprint
Add "realRepoHookBefore=$hookBefore"

$semgrepCore = Join-Path $env:USERPROFILE ".zcode\mimosa-runtime\semgrep-1.136.0\Lib\site-packages\semgrep\bin\semgrep-core.exe"
$coreVersion = if (Test-Path $semgrepCore) { (& $semgrepCore -version 2>&1 | Select-Object -First 1) } else { "NOT_FOUND" }
Add "semgrepCore=$semgrepCore"
Add "semgrepCoreVersion=$coreVersion"
$spotbugs = Get-Command spotbugs -ErrorAction SilentlyContinue
$dependencyCheck = Get-Command dependency-check -ErrorAction SilentlyContinue
Add "spotbugs=$(if ($spotbugs) { $spotbugs.Source } else { 'NOT_AVAILABLE_NOT_SELECTED' })"
Add "dependencyCheck=$(if ($dependencyCheck) { $dependencyCheck.Source } else { 'NOT_AVAILABLE_NOT_SELECTED' })"
Add "mimosaRole=legacy vendor hook only; not used by this suite"

$semgrepLog = Join-Path $runDir "semgrep-rules.log"
$oldEap = $ErrorActionPreference
$ErrorActionPreference = "Continue"
& powershell -NoProfile -ExecutionPolicy Bypass -File (Join-Path $repo "tools\security\Test-SemgrepRules.ps1") 2>&1 |
    Out-File -FilePath $semgrepLog -Encoding UTF8
$semgrepCode = $LASTEXITCODE
$ErrorActionPreference = $oldEap
$semgrepText = Get-Content $semgrepLog -Raw -Encoding UTF8
Add "semgrepRulesExit=$semgrepCode"
if ($semgrepCode -ne 0 -or $semgrepText -notmatch "SEMGREP_RULE_TEST=PASS") {
    Fail "local Semgrep rules positive/negative test failed"
}

$gateLog = Join-Path $runDir "gate-controls.log"
$gateCode = Invoke-NodeScript (Join-Path $repo "tools\security\Test-BillingSecurityGate.mjs") $gateLog
$gateText = Get-Content $gateLog -Raw -Encoding UTF8
Add "gateControlsExit=$gateCode"
if ($gateCode -ne 0 -or $gateText -notmatch "BSG_CONTROLS_VERIFIED") {
    Fail "security gate controls failed"
}

$depRuleLog = Join-Path $runDir "dependency-controls.log"
$depRuleCode = Invoke-NodeScript (Join-Path $repo "tools\security\Test-DependencyInventory.mjs") $depRuleLog
$depRuleText = Get-Content $depRuleLog -Raw -Encoding UTF8
Add "dependencyControlsExit=$depRuleCode"
if ($depRuleCode -ne 0 -or $depRuleText -notmatch "DEPENDENCY_INVENTORY_CONTROLS_VERIFIED") {
    Fail "dependency inventory controls failed"
}

$mvn = (Get-Command mvn -ErrorAction Stop).Source
$depList = Join-Path $runDir "dependency-list.txt"
$depMvnLog = Join-Path $runDir "dependency-list-maven.log"
$depMvnCode = Invoke-Maven -MvnArgs @("-o", "-B", "dependency:list", "-DincludeScope=runtime",
    "-DoutputFile=$depList") -OutFile $depMvnLog
Add "dependencyListMavenExit=$depMvnCode"
$depJson = Join-Path $runDir "dependency-inventory.json"
$depCheckLog = Join-Path $runDir "dependency-inventory.log"
$oldEap = $ErrorActionPreference
$ErrorActionPreference = "Continue"
& node (Join-Path $repo "tools\security\DependencyInventory.mjs") --file $depList `
    --policy (Join-Path $repo "tools\security\dependency-policy.json") 2>&1 |
    Out-File -FilePath $depJson -Encoding UTF8
$depCheckCode = $LASTEXITCODE
$ErrorActionPreference = $oldEap
if ($depCheckCode -eq 0) { Copy-Item $depJson $depCheckLog -Force }
Add "dependencyInventoryExit=$depCheckCode"
if ($depMvnCode -ne 0 -or $depCheckCode -ne 0) { Fail "dependency inventory check failed" }
try {
    $dep = Get-Content $depJson -Raw -Encoding UTF8 | ConvertFrom-Json
    Add "dependencyInventoryPackages=$($dep.packages) unknown=$($dep.unknownPackages) policyChecks=$($dep.policyChecks)"
} catch { Fail "dependency inventory JSON unreadable" }

$osvControlLog = Join-Path $runDir "osv-controls.log"
$osvControlCode = Invoke-NodeScript (Join-Path $repo "tools\security\Test-OsvDependencyCheck.mjs") $osvControlLog
$osvControlText = Get-Content $osvControlLog -Raw -Encoding UTF8
Add "osvControlsExit=$osvControlCode"
if ($osvControlCode -ne 0 -or $osvControlText -notmatch "OSV_DEPENDENCY_CONTROLS_VERIFIED") {
    Fail "OSV fixture controls failed"
}
$osvJson = Join-Path $runDir "osv-dependency-check.json"
$oldEap = $ErrorActionPreference
$ErrorActionPreference = "Continue"
& node (Join-Path $repo "tools\security\OsvDependencyCheck.mjs") --file $depList 2>&1 |
    Out-File -FilePath $osvJson -Encoding UTF8
$osvCode = $LASTEXITCODE
$ErrorActionPreference = $oldEap
Add "osvScanExit=$osvCode"
$osvResult = "UNKNOWN"
if ($osvCode -eq 0) {
    try {
        $osv = Get-Content $osvJson -Raw -Encoding UTF8 | ConvertFrom-Json
        $osvResult = $osv.result
        Add "osvResult=$($osv.result) packages=$($osv.queried) noKnown=$($osv.noKnownVulnerabilities) unknown=$($osv.unknownPackages) vulnerabilities=$($osv.vulnerabilityCount)"
        if ($osv.result -eq "VULNERABILITIES_FOUND") { Fail "OSV reported vulnerabilities requiring review" }
        elseif ($osv.result -eq "PARTIAL_UNKNOWN") { Fail "OSV results contain unknown packages" }
    } catch { Fail "OSV JSON unreadable" }
} else {
    Fail "OSV dependency scan unavailable (exit $osvCode)"
}

$modernClasses = @(
    "com.billing.integration.ContractPermissionTest",
    "com.billing.integration.VoucherSecurityTest",
    "com.billing.integration.ReportGatewayTest"
)
$modernLog = Join-Path $runDir "modern-security.log"
$modernCode = Invoke-Maven -MvnArgs @("-o", "-B", "-f", "p5-modern\pom.xml",
    "-pl", "billing-integration", "-am", "test",
    "-Dtest=ContractPermissionTest,VoucherSecurityTest,ReportGatewayTest",
    "-Dsurefire.failIfNoSpecifiedTests=false") -OutFile $modernLog
$modern = Read-Surefire (Join-Path $repo "p5-modern\billing-integration\target\surefire-reports") $modernClasses
Add "modernSecurityExit=$modernCode tests=$($modern.tests) skipped=$($modern.skipped) failures=$($modern.failures) errors=$($modern.errors) missing=$($modern.missing -join ',')"
if ($modernCode -ne 0 -or $modern.missing.Count -gt 0 -or $modern.tests -le 0 -or
    $modern.skipped -ne 0 -or $modern.failures -ne 0 -or $modern.errors -ne 0) {
    Fail "modern security suite failed"
}

$formalClasses = @(
    "com.billing.app.AppPathsProductionTest",
    "com.billing.security.RoleChangeSessionSecurityTest",
    "com.billing.backup.PathBoundarySecurityTest",
    "com.billing.backup.BackupRestoreTest",
    "com.billing.security.BackupSettingAuditTest",
    "com.billing.backup.RestoreOwnershipIsolationTest",
    "com.billing.security.ExportActorBindingTest",
    "com.billing.security.ReportAuthorizationTest",
    "com.billing.security.PrivilegedGuardNegativeTest",
    "com.billing.security.FamilySecurityTest",
    "com.billing.security.CategoryAuthorizationTest",
    "com.billing.security.ImportAuthorizationTest"
)
$formalLog = Join-Path $runDir "formal-security.log"
$formalCode = Invoke-Maven -MvnArgs @("-o", "-B",
    "-Dtest=AppPathsProductionTest,RoleChangeSessionSecurityTest,PathBoundarySecurityTest,BackupRestoreTest,BackupSettingAuditTest,RestoreOwnershipIsolationTest,ExportActorBindingTest,ReportAuthorizationTest,PrivilegedGuardNegativeTest,FamilySecurityTest,CategoryAuthorizationTest,ImportAuthorizationTest",
    "-Dsurefire.failIfNoSpecifiedTests=false", "test") -OutFile $formalLog
$formal = Read-Surefire (Join-Path $repo "target\surefire-reports") $formalClasses
Add "formalSecurityExit=$formalCode tests=$($formal.tests) skipped=$($formal.skipped) failures=$($formal.failures) errors=$($formal.errors) missing=$($formal.missing -join ',')"
if ($formalCode -ne 0 -or $formal.missing.Count -gt 0 -or $formal.tests -le 0 -or
    $formal.skipped -ne 0 -or $formal.failures -ne 0 -or $formal.errors -ne 0) {
    Fail "formal security suite failed"
}

$hookAfter = HookFingerprint
Add "realRepoHookAfter=$hookAfter"
if ($hookAfter -ne $hookBefore) { Fail "real repository hook changed" }

$result = if ($failures.Count -eq 0) { "SECURITY_ACCEPTANCE_VERIFIED" } else { "SECURITY_ACCEPTANCE_FAILED" }
Add "result=$result"
Add "note=This is not G0_PASS and not RELEASE_APPROVED; Mimosa G0-1 remains BLOCKED."
Add "checkedAt=$(Get-Date -Format o)"
$summary = Join-Path $runDir "CONTROLS_SUMMARY.txt"
$lines | Set-Content -Encoding UTF8 $summary
$json = [ordered]@{
    suite = "billing-security-acceptance"
    result = $result
    head = (& git rev-parse HEAD).Trim()
    checkedAt = (Get-Date -Format o)
    semgrepCoreVersion = $coreVersion
    semgrepRules = @{ exit = $semgrepCode; pass = ($semgrepCode -eq 0) }
    gateControls = @{ exit = $gateCode; pass = ($gateCode -eq 0) }
    dependencyControls = @{ exit = $depRuleCode; pass = ($depRuleCode -eq 0) }
    dependencyInventory = @{ exit = $depCheckCode; pass = ($depCheckCode -eq 0) }
    osvDependency = @{ exit = $osvCode; result = $osvResult }
    modernSecurity = @{ exit = $modernCode; tests = $modern.tests; skipped = $modern.skipped }
    formalSecurity = @{ exit = $formalCode; tests = $formal.tests; skipped = $formal.skipped }
    realRepoHookUnchanged = ($hookAfter -eq $hookBefore)
    failures = $failures
    note = "Not G0_PASS; Mimosa G0-1 remains BLOCKED; proposal approval pending."
}
$json | ConvertTo-Json -Depth 8 | Set-Content -Encoding UTF8 (Join-Path $runDir "CONTROLS_SUMMARY.json")
Write-Output "evidence=$runDir"
if ($result -ne "SECURITY_ACCEPTANCE_VERIFIED") { exit 1 }
exit 0
