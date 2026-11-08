param(
    [Parameter(Mandatory=$true)][string]$OutputDirectory
)
$ErrorActionPreference = 'Stop'
$repo = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$output = [IO.Path]::GetFullPath($OutputDirectory)
$allowed = Join-Path $repo 'docs/trade-fusion/p4-r5-closure-r1/evidence'
if (-not $output.StartsWith($allowed + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) {
    throw 'Evidence output must be a new child directory under the R5 closure evidence directory.'
}
if (Test-Path -LiteralPath $output) { throw 'Refusing to overwrite an existing evidence directory.' }
New-Item -ItemType Directory -Path $output -Force | Out-Null

# File hashing only: no SQLite connection, application launch or writes to protected paths.
$roots = @('dist', 'release-personal', 'data', 'backup', 'logs', 'config')
$files = foreach ($relative in $roots) {
    $path = Join-Path $repo $relative
    if (Test-Path -LiteralPath $path) {
        foreach ($file in Get-ChildItem -LiteralPath $path -File -Recurse) {
            [pscustomobject]@{
                path = [IO.Path]::GetRelativePath($repo, $file.FullName).Replace('\','/')
                length = $file.Length
                sha256 = (Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
            }
        }
    }
}
$files | Sort-Object path | Export-Csv -LiteralPath (Join-Path $output 'protected-files.csv') -NoTypeInformation -Encoding utf8

$legacyRoot = Join-Path (Split-Path $repo) '小管家商贸通'
$legacyManifest = Join-Path $legacyRoot 'legacy-re/evidence/asset-inventory.csv'
$legacy = if (Test-Path -LiteralPath $legacyManifest) {
    foreach ($row in Import-Csv -LiteralPath $legacyManifest) {
        $path = [IO.Path]::GetFullPath((Join-Path $legacyRoot $row.path))
        if (-not $path.StartsWith($legacyRoot + '\', [StringComparison]::OrdinalIgnoreCase)) {
            throw 'Legacy manifest path outside protected root.'
        }
        $actual = if (Test-Path -LiteralPath $path -PathType Leaf) {
            (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash.ToLowerInvariant()
        } else { 'MISSING' }
        [pscustomobject]@{ path=$row.path; expected=$row.sha256; actual=$actual; matches=($actual -eq $row.sha256) }
    }
} else { @() }
$legacy | Export-Csv -LiteralPath (Join-Path $output 'legacy-hash-check.csv') -NoTypeInformation -Encoding utf8

$reports = @()
$skipped = @()
foreach ($file in Get-ChildItem -LiteralPath (Join-Path $repo 'target/surefire-reports') -Filter 'TEST-*.xml' -ErrorAction SilentlyContinue) {
    [xml]$xml = Get-Content -LiteralPath $file.FullName -Raw
    $suite = $xml.testsuite
    $reports += [pscustomobject]@{suite=$suite.name; tests=[int]$suite.tests; failures=[int]$suite.failures; errors=[int]$suite.errors; skipped=[int]$suite.skipped; timestamp=$suite.timestamp; modifiedUtc=$file.LastWriteTimeUtc.ToString('o')}
    foreach ($case in $suite.testcase) {
        if ($null -ne $case.skipped) {
            $skipped += [pscustomobject]@{suite=$suite.name; method=$case.name; reason=$case.skipped.message}
        }
    }
}
$reports | Export-Csv -LiteralPath (Join-Path $output 'existing-test-reports.csv') -NoTypeInformation -Encoding utf8
$skipped | Export-Csv -LiteralPath (Join-Path $output 'existing-skipped-tests.csv') -NoTypeInformation -Encoding utf8
$summary = [ordered]@{
    capturedAtUtc = [DateTime]::UtcNow.ToString('o')
    branch = (& git -C $repo branch --show-current)
    head = (& git -C $repo rev-parse HEAD)
    phase4Tag = (& git -C $repo rev-parse 'billing-phase4-complete^{commit}')
    protectedFiles = @($files).Count
    rootLogs = @($files | Where-Object path -Like 'logs/*').Count
    legacyFiles = @($legacy).Count
    legacyMismatch = @($legacy | Where-Object { -not $_.matches }).Count
    existingXmlFiles = @($reports).Count
    existingXmlTests = ($reports | Measure-Object tests -Sum).Sum
    existingXmlFailures = ($reports | Measure-Object failures -Sum).Sum
    existingXmlErrors = ($reports | Measure-Object errors -Sum).Sum
    existingXmlSkipped = ($reports | Measure-Object skipped -Sum).Sum
    note = 'Existing XML may combine separate runs; not a new full-build result. Real user ledger not opened. Legacy files hashed read-only.'
}
$summary | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $output 'summary.json') -Encoding utf8
$summary | ConvertTo-Json
