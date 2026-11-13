# R12-07d: verify that an RC candidate matches the accepted source tree.
# Read-only: writes only RC_PROVENANCE.txt inside the candidate root.
param(
    [string]$CandidateRoot = "build/r12-rc",
    [string]$SourceCommit = ""
)
$ErrorActionPreference = "Stop"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
Set-Location $repo
$root = Join-Path $repo $CandidateRoot
if (-not (Test-Path $root)) { throw "Candidate root not found: $root" }
$report = Join-Path $root "RC_PROVENANCE.txt"
$lines = [System.Collections.Generic.List[string]]::new()
$problems = [System.Collections.Generic.List[string]]::new()
function Add-Line([string]$text) { $lines.Add($text) | Out-Null; Write-Output $text }

$manifestPath = Join-Path $root "MANIFEST.txt"
if (-not (Test-Path $manifestPath)) { throw "MANIFEST.txt missing: $manifestPath" }
$manifest = @{}
Get-Content $manifestPath | ForEach-Object {
    if ($_ -match '^\s*([^=]+)=(.*)$') { $manifest[$matches[1].Trim()] = $matches[2].Trim() }
}
Add-Line "candidateRoot=$root"
Add-Line "manifestBuiltAt=$($manifest['builtAt'])"
Add-Line "manifestVersion=$($manifest['version'])"

if (-not $SourceCommit) { $SourceCommit = $manifest['sourceCommit'] }
$derived = $false
if (-not $SourceCommit -and $manifest['builtAt']) {
    $SourceCommit = (& git log -1 --format=%H --before="$($manifest['builtAt'])").Trim()
    $derived = $true
}
if (-not $SourceCommit) { throw "Source commit unknown; pass -SourceCommit." }
Add-Line "sourceCommit=$SourceCommit"
Add-Line "sourceCommitDerivedFromBuildTime=$derived"
& git cat-file -e "$SourceCommit^{commit}"
if ($LASTEXITCODE -ne 0) { throw "Source commit not found: $SourceCommit" }
$head = (& git rev-parse HEAD).Trim()
$branch = (& git branch --show-current).Trim()
Add-Line "repoHead=$head"
Add-Line "repoBranch=$branch"

& git diff --quiet $SourceCommit HEAD -- src/main pom.xml
if ($LASTEXITCODE -ne 0) {
    $problems.Add("formal source differs between $SourceCommit and HEAD") | Out-Null
    Add-Line "formalSourceDiff=CHANGED"
    & git diff --stat $SourceCommit HEAD -- src/main pom.xml | ForEach-Object { Add-Line "diff: $_" }
} else {
    Add-Line "formalSourceDiff=UNCHANGED"
}
$dirty = @(& git status --porcelain -- src/main pom.xml)
if ($dirty.Count -gt 0) {
    $problems.Add("formal source worktree is dirty") | Out-Null
    Add-Line "formalWorktree=DIRTY"
    $dirty | ForEach-Object { Add-Line "dirty: $_" }
} else {
    Add-Line "formalWorktree=CLEAN"
}

$jar = Join-Path $root "app-image\BillingRC\app\billing.jar"
if (-not (Test-Path $jar)) {
    $problems.Add("app/billing.jar missing") | Out-Null
    Add-Line "appJar=MISSING"
} else {
    $jarHash = (Get-FileHash $jar -Algorithm SHA256).Hash.ToLower()
    Add-Line "appJarSha256=$jarHash"
    if ($manifest['inputJarSha256'] -and $manifest['inputJarSha256'] -ne $jarHash) {
        $problems.Add("app jar hash differs from manifest inputJarSha256") | Out-Null
        Add-Line "inputJarHashMatch=FAILED"
    } elseif ($manifest['inputJarSha256']) {
        Add-Line "inputJarHashMatch=PASS"
    } else {
        Add-Line "inputJarHashMatch=MANIFEST_ABSENT"
    }
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [System.IO.Compression.ZipFile]::OpenRead($jar)
    try {
        $entry = $zip.Entries | Where-Object { $_.FullName -eq "com/billing/Launcher.class" }
        if ($entry) { Add-Line "launcherClass=PASS" }
        else { $problems.Add("com/billing/Launcher.class missing from app jar") | Out-Null; Add-Line "launcherClass=MISSING" }
    } finally { $zip.Dispose() }
}

$runtime = Join-Path $root "app-image\BillingRC\runtime"
if ((Test-Path (Join-Path $runtime "bin\server\jvm.dll")) -or (Test-Path (Join-Path $runtime "bin\jvm.dll"))) {
    Add-Line "bundledRuntime=PASS"
} else {
    $problems.Add("bundled runtime jvm.dll missing") | Out-Null
    Add-Line "bundledRuntime=MISSING"
}
$required = @("javafx-base-21*.jar", "javafx-graphics-21*.jar", "javafx-controls-21*.jar", "sqlite-jdbc-*.jar")
$lib = Join-Path $root "app-image\BillingRC\app\lib"
foreach ($pattern in $required) {
    $found = @(Get-ChildItem $lib -Filter $pattern -ErrorAction SilentlyContinue)
    if ($found.Count -gt 0) { Add-Line "dependency[$pattern]=PASS" }
    else { $problems.Add("dependency missing: $pattern") | Out-Null; Add-Line "dependency[$pattern]=MISSING" }
}

$hashFile = Join-Path $root "SHA256SUMS.txt"
if (-not (Test-Path $hashFile)) {
    $problems.Add("SHA256SUMS.txt missing") | Out-Null
    Add-Line "hashManifest=MISSING"
} else {
    $checked = 0; $bad = 0
    Get-Content $hashFile | Where-Object { $_ -match '^([0-9a-fA-F]{64})\s{2}(.+)$' } | ForEach-Object {
        $expected = $matches[1].ToLower()
        $relative = $matches[2]
        $path = Join-Path $root $relative
        if (-not (Test-Path $path)) { $bad++; Add-Line "hashMissing=$relative"; return }
        $actual = (Get-FileHash $path -Algorithm SHA256).Hash.ToLower()
        if ($actual -ne $expected) { $bad++; Add-Line "hashMismatch=$relative" }
        $checked++
    }
    Add-Line "hashEntriesChecked=$checked"
    Add-Line "hashEntriesFailed=$bad"
    if ($bad -gt 0 -or $checked -eq 0) { $problems.Add("SHA256SUMS verification failed") | Out-Null }
}

if ($problems.Count -eq 0) {
    Add-Line "result=RC_PROVENANCE_VERIFIED"
} else {
    Add-Line "result=RC_PROVENANCE_FAILED"
    $problems | ForEach-Object { Add-Line "problem=$_" }
}
Add-Line "checkedAt=$(Get-Date -Format o)"
$lines | Set-Content -Encoding UTF8 $report
Write-Output "report=$report"
if ($problems.Count -gt 0) { exit 1 }
exit 0
