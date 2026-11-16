# V4 unified isolated workbench launcher (development only).
# Tabs: formal trade workbench FXML + report center + 19-dataset modern browser.
# Requires the root artifact installed: mvn -o -Dmaven.test.skip=true install
$ErrorActionPreference = "Stop"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
Set-Location $repo
if (-not (Test-Path "$env:USERPROFILE\.m2\repository\com\billing\billing\2.1.0\billing-2.1.0.jar")) {
    throw "Root artifact com.billing:billing:2.1.0 not installed. Run: mvn -o -Dmaven.test.skip=true install"
}
& mvn -o -q -f p5-modern/pom.xml -pl billing-formal-isolated -am -DskipTests package
if ($LASTEXITCODE -ne 0) { throw "Build failed." }
$cpFile = Join-Path $repo "build\formal-isolated-cp.txt"
& mvn -o -q -f p5-modern/pom.xml -pl billing-formal-isolated dependency:build-classpath `
    "-Dmdep.outputFile=$cpFile"
if ($LASTEXITCODE -ne 0 -or -not (Test-Path $cpFile)) { throw "Classpath build failed." }
$cp = (Join-Path $repo "p5-modern\billing-formal-isolated\target\classes") + ";" + (Get-Content $cpFile -Raw)
$home = Join-Path $repo "build\formal-isolated-unified"
Write-Output "ISOLATED_HOME=$home"
Write-Output "NOTE: dev-only unified acceptance app; it never opens %LOCALAPPDATA%\Billing."
& java "-Dbilling.isolated.home=$home" -cp $cp com.billing.formal.isolated.UnifiedIsolatedApp
exit $LASTEXITCODE
