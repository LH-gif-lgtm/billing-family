# ZIP capability probe: compile the probe against the packaged jar and run a full
# opening -> vouchers -> aging -> profit gate -> reversal -> re-init loop.
# Probe source was authored via Write tool; this script only compiles and runs it.
$ErrorActionPreference = "Stop"
$probeDir = $PSScriptRoot
$classes = Join-Path $probeDir "classes"
New-Item -ItemType Directory -Force -Path $classes | Out-Null
$jar = Join-Path $PSScriptRoot "..\r12-rc\input\billing.jar"
$libDir = Join-Path $PSScriptRoot "..\r12-rc\input\lib"
$libs = (Get-ChildItem $libDir -Filter *.jar | ForEach-Object { $_.FullName }) -join ';'
$cp = "$jar;$libs;$classes"
$javacOut = & javac -encoding UTF-8 -cp $cp -d $classes (Join-Path $probeDir "ZipCapabilityProbe.java") 2>&1
if ($LASTEXITCODE -ne 0) {
    $javacOut | ForEach-Object { Write-Output $_ }
    throw "probe compile failed"
}
$out = & java "-Dfile.encoding=UTF-8" -cp $cp ZipCapabilityProbe 2>&1
$code = $LASTEXITCODE
$out | ForEach-Object { Write-Output $_ }
if ($code -ne 0) { throw "probe run failed" }
