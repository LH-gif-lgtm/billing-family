param(
    [string]$Repo = ""
)
$ErrorActionPreference = "Stop"
$repoPath = if ($Repo) { (Resolve-Path $Repo).Path } else { (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path }
Set-Location $repoPath
$mvn = (Get-Command mvn -ErrorAction Stop).Source
$log = Join-Path $repoPath "build\security-classpath-prepare.log"
New-Item -ItemType Directory -Force -Path (Join-Path $repoPath "build") | Out-Null
function Invoke-Maven([string[]]$MvnArgs) {
    $old = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    & $mvn @MvnArgs 2>&1 | Out-File -FilePath $log -Append -Encoding UTF8
    $code = $LASTEXITCODE
    $ErrorActionPreference = $old
    if ($code -ne 0) { throw "Maven failed ($code): $($MvnArgs -join ' ')" }
}
Invoke-Maven @("-o", "-q", "-DskipTests", "test-compile")
Invoke-Maven @("-o", "-q", "-f", "p5-modern\pom.xml", "-DskipTests", "test-compile")
$rootCp = Join-Path $repoPath "build\cp-root.txt"
$integrationCp = Join-Path $repoPath "p5-modern\billing-integration\build\cp-integration.txt"
$formalCp = Join-Path $repoPath "p5-modern\billing-formal-isolated\build\cp-formal.txt"
Invoke-Maven @("-o", "-q", "dependency:build-classpath", "-Dmdep.outputFile=$rootCp", "-DincludeScope=test")
Invoke-Maven @("-o", "-q", "-f", "p5-modern\pom.xml", "-pl", "billing-integration",
    "dependency:build-classpath", "-Dmdep.outputFile=$integrationCp", "-DincludeScope=test")
Invoke-Maven @("-o", "-q", "-f", "p5-modern\pom.xml", "-pl", "billing-formal-isolated",
    "dependency:build-classpath", "-Dmdep.outputFile=$formalCp", "-DincludeScope=test")
$rootTargets = @(
    (Join-Path $repoPath "target\classes"),
    (Join-Path $repoPath "target\test-classes"),
    (Join-Path $repoPath "p5-modern\billing-integration\target\classes"),
    (Join-Path $repoPath "p5-modern\billing-integration\target\test-classes"),
    (Join-Path $repoPath "p5-modern\billing-formal-isolated\target\classes"),
    (Join-Path $repoPath "p5-modern\billing-formal-isolated\target\test-classes")
)
$parts = @()
$parts += $rootTargets
if (Test-Path $rootCp) { $parts += (Get-Content $rootCp -Raw -Encoding UTF8).Trim() }
if (Test-Path $integrationCp) { $parts += (Get-Content $integrationCp -Raw -Encoding UTF8).Trim() }
if (Test-Path $formalCp) { $parts += (Get-Content $formalCp -Raw -Encoding UTF8).Trim() }
$classpath = ($parts | Where-Object { $_ -and $_.Trim() }) -join ";"
$out = Join-Path $repoPath "build\security-classpath.txt"
[IO.File]::WriteAllText($out, $classpath, (New-Object Text.UTF8Encoding($false)))
Write-Output "SECURITY_CLASSPATH_READY path=$out bytes=$((Get-Item $out).Length)"
