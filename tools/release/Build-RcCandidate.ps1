param(
    [string]$OutputRoot = "build/r12-rc",
    [switch]$SkipTests
)
$ErrorActionPreference = "Stop"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
Set-Location $repo
$root = Join-Path $repo $OutputRoot
if ($root -notmatch [regex]::Escape((Join-Path $repo "build"))) {
    throw "OutputRoot must stay under the repository build directory."
}
if (Test-Path $root) { Remove-Item -Recurse -Force $root }
New-Item -ItemType Directory -Force -Path $root | Out-Null
$status = [System.Collections.Generic.List[string]]::new()
$status.Add("candidateRoot=$root")

$candidates = @()
if ($env:JAVA_HOME) { $candidates += $env:JAVA_HOME }
$candidates += Get-ChildItem "C:\Program Files\Java" -Directory -ErrorAction SilentlyContinue |
    Where-Object { $_.Name -like "jdk-21*" } | ForEach-Object { $_.FullName }
$jdk = $candidates | Where-Object { Test-Path (Join-Path $_ "bin\jpackage.exe") } | Select-Object -First 1
if (-not $jdk) { throw "No JDK 21 with jpackage found; installer build BLOCKED." }
$jpackage = Join-Path $jdk "bin\jpackage.exe"
$status.Add("jdk=$jdk")
$status.Add("jpackageVersion=$(& $jpackage --version)")

# V6.0-C：正式载荷依赖现代契约/智能库存模块。先安装到本地仓库，根构建才能解析。
& mvn -B -f (Join-Path $repo "p5-modern\pom.xml") -pl billing-integration -am install -DskipTests
if ($LASTEXITCODE -ne 0) { throw "Modern module install failed." }

$mvnArgs = @("-B", "package", "dependency:copy-dependencies",
    "-DoutputDirectory=$root\input\lib", "-DincludeScope=runtime")
if ($SkipTests) { $mvnArgs = @("-B", "-DskipTests", "package", "dependency:copy-dependencies",
    "-DoutputDirectory=$root\input\lib", "-DincludeScope=runtime") }
& mvn @mvnArgs
if ($LASTEXITCODE -ne 0) { throw "Maven build failed." }
New-Item -ItemType Directory -Force -Path (Join-Path $root "input") | Out-Null
Copy-Item "target\billing.jar" (Join-Path $root "input\billing.jar") -Force
$sourceCommit = (& git rev-parse HEAD).Trim()
$sourceBranch = (& git branch --show-current).Trim()
$formalDirty = @(& git status --porcelain -- src/main pom.xml)
$inputJarHash = (Get-FileHash (Join-Path $root "input\billing.jar") -Algorithm SHA256).Hash.ToLower()

$appImage = Join-Path $root "app-image"
$env:LOCALAPPDATA = Join-Path $root "sandbox\LocalAppData"
$env:APPDATA = Join-Path $root "sandbox\AppData"
New-Item -ItemType Directory -Force -Path $env:LOCALAPPDATA, $env:APPDATA | Out-Null
$buildStatus = "APP_IMAGE_NOT_BUILT"
try {
    & $jpackage --type app-image --name BillingRC --dest $appImage --input (Join-Path $root "input") `
        --main-jar billing.jar --main-class com.billing.Launcher `
        --add-modules java.base,java.desktop,java.logging,java.sql,java.xml,java.management,java.naming,java.scripting,jdk.crypto.ec,jdk.unsupported `
        --java-options "-Dfile.encoding=UTF-8"
    if ($LASTEXITCODE -eq 0) { $buildStatus = "APP_IMAGE_BUILT" }
} catch {
    $status.Add("jpackageError=$($_.Exception.Message)")
}
$status.Add("buildStatus=$buildStatus")

$exe = Get-ChildItem $appImage -Recurse -Filter "BillingRC.exe" -ErrorAction SilentlyContinue |
    Select-Object -First 1
if (-not $exe) {
    $launcher = Join-Path $root "run-billing.cmd"
    "@echo off`r`njava -cp `"%~dp0input\billing.jar;%~dp0input\lib\*`" com.billing.Launcher" |
        Set-Content -Encoding ASCII $launcher
    $status.Add("fallbackLauncher=$launcher")
}

$manifest = Join-Path $root "MANIFEST.txt"
@(
    "product=Billing",
    "version=2.1.0",
    "jdkPath=$jdk",
    "jpackage=$(& $jpackage --version)",
    "builtAt=$(Get-Date -Format o)",
    "sourceCommit=$sourceCommit",
    "sourceBranch=$sourceBranch",
    "formalWorktreeClean=$($formalDirty.Count -eq 0)",
    "inputJarSha256=$inputJarHash",
    "scope=isolated-candidate; formal data dirs untouched"
) | Set-Content -Encoding UTF8 $manifest
$hashFile = Join-Path $root "SHA256SUMS.txt"
Get-ChildItem $root -Recurse -File | Where-Object {
    $_.FullName -notmatch "sandbox" -and $_.Name -ne "SHA256SUMS.txt"
} | ForEach-Object {
    "$((Get-FileHash $_.FullName -Algorithm SHA256).Hash.ToLower())  $($_.FullName.Substring($root.Length + 1))"
} | Set-Content -Encoding ASCII $hashFile
$status.Add("manifest=$manifest")
$status.Add("hashes=$hashFile")
$status.Add("installerStatus=NOT_VERIFIED (no WiX; app-image/classpath only)")
$status.Add("launchStatus=NOT_VERIFIED (GUI not started in sandbox)")
$status | Set-Content -Encoding UTF8 (Join-Path $root "STATUS.txt")
$status | ForEach-Object { Write-Output $_ }
