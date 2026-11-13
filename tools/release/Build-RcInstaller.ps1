# R12-07b preparation: build an MSI/EXE installer when WiX is available.
# Without WiX this script records an explicit BLOCKED status and changes nothing.
param(
    [string]$OutputRoot = "build/r12-installer",
    [string]$Version = "2.1.0"
)
$ErrorActionPreference = "Stop"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
Set-Location $repo
$root = Join-Path $repo $OutputRoot
if ($root -notmatch [regex]::Escape((Join-Path $repo "build"))) {
    throw "OutputRoot must stay under the repository build directory."
}
New-Item -ItemType Directory -Force -Path $root | Out-Null
$status = [System.Collections.Generic.List[string]]::new()
$status.Add("outputRoot=$root")
$status.Add("checkedAt=$(Get-Date -Format o)")

$candidates = @()
if ($env:JAVA_HOME) { $candidates += $env:JAVA_HOME }
$candidates += Get-ChildItem "C:\Program Files\Java" -Directory -ErrorAction SilentlyContinue |
    Where-Object { $_.Name -like "jdk-21*" } | ForEach-Object { $_.FullName }
$jdk = $candidates | Where-Object { Test-Path (Join-Path $_ "bin\jpackage.exe") } | Select-Object -First 1
if (-not $jdk) { throw "No JDK 21 with jpackage found." }
$jpackage = Join-Path $jdk "bin\jpackage.exe"
$status.Add("jdk=$jdk")

$wix = Get-Command candle.exe -ErrorAction SilentlyContinue
$light = Get-Command light.exe -ErrorAction SilentlyContinue
if (-not $wix -or -not $light) {
    $localWix = Join-Path $repo "build\tools\wix314"
    if ((Test-Path (Join-Path $localWix "candle.exe")) -and (Test-Path (Join-Path $localWix "light.exe"))) {
        $env:PATH = $localWix + ";" + $env:PATH
        $status.Add("wixSource=local:$localWix")
        $wix = Get-Command candle.exe -ErrorAction SilentlyContinue
        $light = Get-Command light.exe -ErrorAction SilentlyContinue
    }
}
if (-not $wix -or -not $light) {
    $status.Add("wixStatus=NOT_FOUND")
    $status.Add("installerStatus=BLOCKED")
    $status.Add("reason=WiX 3.x (candle.exe/light.exe) is not installed; jpackage cannot build MSI/EXE.")
    $status.Add("unblock=Install WiX 3.x and re-run this script; no global tool was installed automatically.")
    $status | Set-Content -Encoding UTF8 (Join-Path $root "INSTALLER_STATUS.txt")
    $status | ForEach-Object { Write-Output $_ }
    exit 2
}
$status.Add("wixStatus=FOUND")
$status.Add("candle=$($wix.Source)")
$status.Add("light=$($light.Source)")

$input = Join-Path $repo "build\r12-rc\input"
if (-not (Test-Path (Join-Path $input "billing.jar"))) {
    throw "Candidate input missing; run Build-RcCandidate.ps1 first."
}
# Per-machine MSI: installs under Program Files\Billing.
# Per-user MSI would install under %LOCALAPPDATA%\Billing, colliding with the
# application's data root (%LOCALAPPDATA%\Billing). Do not enable per-user here
# without a separate program/data layout.
& $jpackage --type msi --name Billing --app-version $Version --dest $root `
    --input $input --main-jar billing.jar --main-class com.billing.Launcher `
    --add-modules java.base,java.desktop,java.logging,java.sql,java.xml,java.management,java.naming,java.scripting,jdk.crypto.ec,jdk.unsupported `
    --java-options "-Dfile.encoding=UTF-8" `
    --vendor "Billing" --description "Billing offline finance and trade" `
    --win-upgrade-uuid "75453E03-80E2-4682-96C3-66652429C9B9" `
    --win-dir-chooser --win-menu --win-shortcut
if ($LASTEXITCODE -ne 0) {
    $status.Add("installerStatus=BUILD_FAILED")
    $status | Set-Content -Encoding UTF8 (Join-Path $root "INSTALLER_STATUS.txt")
    throw "jpackage MSI build failed."
}
$msi = Get-ChildItem $root -Filter *.msi | Select-Object -First 1
$status.Add("installerStatus=INSTALLER_BUILT")
$status.Add("msi=$($msi.FullName)")
$status.Add("msiSha256=$((Get-FileHash $msi.FullName -Algorithm SHA256).Hash.ToLower())")
$status.Add("lifecycle=NOT_VERIFIED (install/upgrade/uninstall must be tested in a controlled environment)")
$status | Set-Content -Encoding UTF8 (Join-Path $root "INSTALLER_STATUS.txt")
$status | ForEach-Object { Write-Output $_ }
