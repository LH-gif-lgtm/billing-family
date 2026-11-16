# Fetch the official Eclipse Temurin 21 JDK for isolated release rebuild (V4 §9).
# Uses curl.exe with https-only redirects; validates SHA-256 from the Adoptium API.
$ErrorActionPreference = "Stop"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$root = Join-Path $repo "build\temurin"
New-Item -ItemType Directory -Force -Path $root | Out-Null

function Assert-PublicHttps([string]$url) {
    $uri = [Uri]$url
    if ($uri.Scheme -ne "https") { throw "non-https URL rejected: $url" }
    $hostName = $uri.Host.ToLowerInvariant()
    $isLocal = $hostName -eq "localhost"
    $isMdns = $hostName.EndsWith(".local")
    $isIpv4 = $hostName -match '^\d+\.\d+\.\d+\.\d+$'
    $isIpv6 = $hostName.Contains(":")
    if ($isLocal -or $isMdns -or $isIpv4 -or $isIpv6) {
        throw "private/reserved host rejected: $hostName"
    }
}

$api = "https://api.adoptium.net/v3/assets/latest/21/hotspot?architecture=x64&image_type=jdk&os=windows&vendor=eclipse&release_type=ga"
Assert-PublicHttps $api
$jsonPath = Join-Path $root "adoptium.json"
& curl.exe -sS --fail --max-time 60 -H "Accept: application/json" $api -o $jsonPath
if ($LASTEXITCODE -ne 0) { throw "Adoptium API request failed with exit $LASTEXITCODE" }
$assets = Get-Content $jsonPath -Raw | ConvertFrom-Json
if (-not $assets -or -not $assets[0].binary.package) { throw "Adoptium API returned no package" }
$pkg = $assets[0].binary.package
$link = [string]$pkg.link
$name = [string]$pkg.name
$expected = ([string]$pkg.checksum).ToLowerInvariant()
Assert-PublicHttps $link
"TEMURIN_SOURCE=$link"
"TEMURIN_NAME=$name"
"TEMURIN_SHA256=$expected"
$zip = Join-Path $root $name
$actual = if (Test-Path $zip) { (Get-FileHash $zip -Algorithm SHA256).Hash.ToLowerInvariant() } else { "" }
if ($actual -eq $expected) {
    "TEMURIN_DOWNLOAD_REUSED=$zip"
} else {
    # schannel revocation lookup is unavailable offline; TLS certificate validation stays on
    # and the artifact is pinned by the SHA-256 published over the TLS API response.
    & curl.exe -L --fail --ssl-no-revoke --proto-redir =https --max-time 900 --retry 2 -o $zip $link
    if ($LASTEXITCODE -ne 0) { throw "Temurin download failed with exit $LASTEXITCODE" }
    $actual = (Get-FileHash $zip -Algorithm SHA256).Hash.ToLowerInvariant()
}
if ($actual -ne $expected) { throw "SHA-256 mismatch: expected=$expected actual=$actual" }
"TEMURIN_DOWNLOAD_SHA256_VERIFIED=$actual"
$dest = Join-Path $root "temurin-21"
if (Test-Path $dest) { Remove-Item -Recurse -Force $dest }
Expand-Archive -Path $zip -DestinationPath $dest -Force
$java = Get-ChildItem $dest -Recurse -Filter java.exe |
    Where-Object { $_.FullName -like "*\bin\java.exe" } | Select-Object -First 1
if (-not $java) { throw "java.exe not found in archive" }
$jdkHome = Split-Path (Split-Path $java.FullName -Parent) -Parent
"TEMURIN_HOME=$jdkHome"
$javaCmd = "`"$($java.FullName)`""
$oldEap = $ErrorActionPreference
$ErrorActionPreference = "Continue"
& cmd.exe /c "$javaCmd -version 2>&1" | ForEach-Object { "TEMURIN_JAVA=$_" }
$release = Join-Path $jdkHome "release"
if (Test-Path $release) {
    Get-Content $release | Where-Object { $_ -match "IMPLEMENTOR|IMPLEMENTOR_VERSION|JAVA_VERSION" } |
        ForEach-Object { "TEMURIN_RELEASE=$_" }
}
& cmd.exe /c "$javaCmd -XshowSettings:properties -version 2>&1" |
    Where-Object { $_ -match "java.vendor =|java.runtime.version =|java.version =" } |
    ForEach-Object { "TEMURIN_PROPERTY=$($_ -replace '^\s+', '')" }
$ErrorActionPreference = $oldEap
