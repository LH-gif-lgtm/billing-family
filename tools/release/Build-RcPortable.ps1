# Build a portable ZIP from the isolated app-image. No system install.
param(
    [string]$CandidateRoot = "build\r12-rc",
    [string]$OutputRoot = "build\r12-portable",
    [string]$Version = "2.1.0"
)
$ErrorActionPreference = "Stop"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
Set-Location $repo
$candidate = Join-Path $repo $CandidateRoot
$source = Get-ChildItem (Join-Path $candidate "app-image") -Recurse -Filter BillingRC.exe -ErrorAction SilentlyContinue |
    Select-Object -First 1
if (-not $source) { throw "BillingRC.exe not found; build the candidate first." }
$sourceDir = $source.Directory.FullName
$root = Join-Path $repo $OutputRoot
if ($root -notmatch [regex]::Escape((Join-Path $repo "build"))) {
    throw "OutputRoot must stay under the repository build directory."
}
if (Test-Path $root) { Remove-Item -Recurse -Force $root }
New-Item -ItemType Directory -Force -Path $root | Out-Null
$stage = Join-Path $root "BillingRC"
Copy-Item $sourceDir $stage -Recurse
$fixedTime = [DateTime]::Parse("2026-01-01T00:00:00Z", [Globalization.CultureInfo]::InvariantCulture, [Globalization.DateTimeStyles]::RoundtripKind)
$guide = Join-Path $repo "docs\trade-fusion\final-delivery\CANDIDATE_USER_GUIDE.md"
if (Test-Path $guide) { Copy-Item $guide (Join-Path $stage "USER_GUIDE.md") }
$notices = Join-Path $repo "docs\trade-fusion\final-delivery\THIRD_PARTY_NOTICES.md"
if (-not (Test-Path $notices)) {
    throw "THIRD_PARTY_NOTICES.md missing; run: node tools/security/LicenseAudit.mjs --write-notices docs/trade-fusion/final-delivery/THIRD_PARTY_NOTICES.md"
}
Copy-Item $notices (Join-Path $stage "THIRD_PARTY_NOTICES.md")
# Normalize every staged entry timestamp before zipping. app-image rebuilds produce
# fresh mtimes even when bytes are identical; without this the ZIP hash changes per
# build. Children are stamped before parents so directory mtimes stay fixed.
Get-ChildItem $stage -Recurse -Force | Sort-Object FullName -Descending | ForEach-Object {
    if ($_.Attributes -band [IO.FileAttributes]::ReadOnly) {
        $_.Attributes = $_.Attributes -bxor [IO.FileAttributes]::ReadOnly
    }
    $_.LastWriteTimeUtc = $fixedTime
    $_.CreationTimeUtc = $fixedTime
}
[IO.Directory]::SetLastWriteTimeUtc($stage, $fixedTime)
[IO.Directory]::SetCreationTimeUtc($stage, $fixedTime)
$zip = Join-Path $root "BillingRC-$Version-portable.zip"
Add-Type -AssemblyName System.IO.Compression.FileSystem
[System.IO.Compression.ZipFile]::CreateFromDirectory($stage, $zip,
    [System.IO.Compression.CompressionLevel]::Optimal, $true)
$hash = (Get-FileHash $zip -Algorithm SHA256).Hash.ToLower()
Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive = [System.IO.Compression.ZipFile]::OpenRead($zip)
try {
    $names = $archive.Entries | ForEach-Object { $_.FullName }
    $required = @("BillingRC\BillingRC.exe", "BillingRC\runtime\bin\server\jvm.dll",
            "BillingRC\app\billing.jar", "BillingRC\USER_GUIDE.md",
            "BillingRC\THIRD_PARTY_NOTICES.md")
    $missing = $required | Where-Object { $names -notcontains $_ }
} finally { $archive.Dispose() }
$status = @(
    "product=Billing",
    "version=$Version",
    "archive=$zip",
    "bytes=$((Get-Item $zip).Length)",
    "sha256=$hash",
    "source=$sourceDir",
    "entries=$($names.Count)",
    "missing=$($missing -join ',')",
    "result=$(if ($missing.Count -eq 0) { 'PORTABLE_ARCHIVE_BUILT' } else { 'PORTABLE_ARCHIVE_FAILED' })",
    "checkedAt=$(Get-Date -Format o)"
)
$status | Set-Content -Encoding UTF8 (Join-Path $root "PORTABLE_STATUS.txt")
$status | ForEach-Object { Write-Output $_ }
if ($missing.Count -gt 0) { exit 1 }
exit 0
