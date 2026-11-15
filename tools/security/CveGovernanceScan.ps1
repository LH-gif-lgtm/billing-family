# G0V2-13 weekly CVE governance scan (fail-closed wrapper).
# Runs: dependency tree -> policy inventory -> OSV batch query, keeps raw evidence,
# and exits non-zero unless the scan itself provably succeeded.
# Exit codes: 0 = scan completed (result may still be VULNERABILITIES_FOUND);
#             2 = VULNERABILITIES_FOUND (blocking per approved policy);
#             1 = tool/coverage failure (fail-closed; must never read as "no vulns").
param(
    [string]$Repo = "",
    [switch]$SkipNetwork,
    [string]$OsvFixture = "",
    [string]$ExceptionRegistry = ""
)
$ErrorActionPreference = "Stop"
$repoPath = if ($Repo) { (Resolve-Path $Repo).Path } else { (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path }
Set-Location $repoPath
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
$evidenceDir = Join-Path $repoPath "docs\trade-fusion\final-delivery\evidence\cve-governance\$stamp"
New-Item -ItemType Directory -Force -Path $evidenceDir | Out-Null
function Info([string]$line) { Write-Output $line; Add-Content -Path (Join-Path $evidenceDir "REPORT.txt") -Value $line }
Info "schema=billing-cve-governance/v1"
Info "scanStarted=$(Get-Date -Format o)"
$commit = (& git rev-parse HEAD).Trim()
Info "sourceCommit=$commit"
$nodeVersion = (& node --version).Trim()
Info "nodeVersion=$nodeVersion"
$mvnOk = $false
try {
    & mvn -o -B -q dependency:tree -DoutputFile="$repoPath\build\cve-governance-tree.txt" 2>&1 |
        Out-File -FilePath (Join-Path $evidenceDir "mvn-tree.log") -Encoding UTF8
    $mvnOk = ($LASTEXITCODE -eq 0) -and ((Get-Item (Join-Path $repoPath "build\cve-governance-tree.txt")).Length -gt 0)
} catch {
    Info "mvnTreeError=$($_.Exception.Message)"
}
if (-not $mvnOk) { Info "result=COVERAGE_FAILURE"; throw "dependency tree failed (fail-closed)" }
# Normalize tree decorations: replace "+- "/"|  " prefixes with leading spaces
# so every package line matches the node scripts' ^\s+ requirement.
$rawTree = Get-Content (Join-Path $repoPath "build\cve-governance-tree.txt")
$normalized = $rawTree | ForEach-Object {
    if ($_ -match '^[A-Za-z0-9_.-]+:[A-Za-z0-9_.-]+:jar') { "    " + $_ }
    elseif ($_ -match '^[\| \+\-]+\s*[A-Za-z0-9_.-]+:[A-Za-z0-9_.-]+:jar') { "    " + ($_ -replace '^[\| \+\-]+\s*', '') }
}
Set-Content -Path (Join-Path $repoPath "build\cve-governance-normalized.txt") -Value $normalized -Encoding ASCII
$treeLines = $normalized.Count
Info "packageLines=$treeLines"
Info "scope=full resolved dependency tree (direct + transitive)"

$inventoryOut = Join-Path $evidenceDir "inventory.json"
& node tools\security\DependencyInventory.mjs --file (Join-Path $repoPath "build\cve-governance-normalized.txt") 2>&1 |
    Tee-Object -FilePath $inventoryOut | Out-Null
if ($LASTEXITCODE -ne 0) { Info "result=COVERAGE_FAILURE"; throw "dependency inventory failed (fail-closed)" }
Info "inventoryExit=0"

$osvOut = Join-Path $evidenceDir "osv.json"
if ($SkipNetwork) {
    Info "osvSkipped=SkipNetwork"
    $osvExit = 0
    $osvResult = "SKIPPED_BY_FLAG"
} else {
    $osvLog = Join-Path $evidenceDir "osv.log"
    $osvArgs = @("tools\security\OsvDependencyCheck.mjs",
        "--file", (Join-Path $repoPath "build\cve-governance-normalized.txt"))
    if ($OsvFixture) {
        if (-not (Test-Path $OsvFixture)) { Info "result=COVERAGE_FAILURE"; throw "OsvFixture not found" }
        $osvArgs += @("--fixture", (Resolve-Path $OsvFixture).Path)
    }
    & node @osvArgs 2>&1 |
        Tee-Object -FilePath $osvLog | Out-Null
    $osvExit = $LASTEXITCODE
    if (Test-Path $inventoryOut) { }
    # keep raw osv json alongside
    $raw = Get-Content $osvLog -Raw
    $idx = $raw.IndexOf("{")
    if ($idx -ge 0) { Set-Content -Path $osvOut -Value $raw.Substring($idx) -Encoding UTF8 }
    if ($osvExit -eq 1 -or $osvExit -eq 3) {
        Info "result=COVERAGE_FAILURE"
        Info "osvExit=$osvExit"
        throw "OSV scan unavailable (fail-closed): exit $osvExit"
    }
    if ($osvExit -ne 0) { Info "result=COVERAGE_FAILURE"; throw "OSV unexpected exit $osvExit" }
    try {
        $parsed = Get-Content $osvOut -Raw | ConvertFrom-Json
        $osvResult = $parsed.result
        Info "osvResult=$osvResult"
        Info "osvPackages=$($parsed.packages) queried=$($parsed.queried) noKnown=$($parsed.noKnownVulnerabilities) unknown=$($parsed.unknownPackages) vulns=$($parsed.vulnerabilityCount)"
        if ($osvResult -eq "VULNERABILITIES_FOUND") {
            $registryPath = if ($ExceptionRegistry) {
                (Resolve-Path $ExceptionRegistry).Path
            } else {
                Join-Path $repoPath "tools\security\cve-exceptions.json"
            }
            $exceptionLog = Join-Path $evidenceDir "cve-exceptions.log"
            $oldEap = $ErrorActionPreference
            $ErrorActionPreference = "Continue"
            & node tools\security\CveExceptionGate.mjs --osv $osvOut `
                --registry $registryPath `
                --json-out (Join-Path $evidenceDir "cve-exceptions.json") 2>&1 |
                Tee-Object -FilePath $exceptionLog | Out-Null
            $exceptionExit = $LASTEXITCODE
            $ErrorActionPreference = $oldEap
            if ($exceptionExit -eq 1) {
                Info "result=COVERAGE_FAILURE"
                throw "CVE exception gate failed (fail-closed): exit 1"
            }
            if ($exceptionExit -eq 2) {
                Info "severityPolicy=any VULNERABILITIES_FOUND blocks unless an approved exact exception exists"
                Info "cveExceptionGate=BLOCK"
                Info "scanFinished=$(Get-Date -Format o)"
                exit 2
            }
            if ($exceptionExit -ne 0) {
                Info "result=COVERAGE_FAILURE"
                throw "CVE exception gate unexpected exit $exceptionExit"
            }
            Info "cveExceptionGate=ALL_EXCEPTED"
        }
        if ($osvResult -ne "NO_KNOWN_VULNERABILITIES" -and $osvResult -ne "VULNERABILITIES_FOUND") {
            Info "result=PARTIAL_UNKNOWN_NOT_PASS"
            Info "scanFinished=$(Get-Date -Format o)"
            exit 1
        }
    } catch {
        Info "result=OUTPUT_CORRUPTION"
        throw "OSV output unreadable (fail-closed): $($_.Exception.Message)"
    }
}
Info "scanFinished=$(Get-Date -Format o)"
if ($osvResult -eq 'SKIPPED_BY_FLAG') {
    Info "result=SCAN_SKIPPED_NO_CVE_VERDICT"
    exit 1
}
Info "result=SCAN_COMPLETED_NO_KNOWN_VULNERABILITIES"
exit 0
