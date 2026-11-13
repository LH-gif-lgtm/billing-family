param([Parameter(ValueFromRemainingArguments = $true)][string[]]$Args)
$cli = Join-Path $env:USERPROFILE ".zcode\cli\plugins\cache\zcode-plugins-official\mimosa\1.0.3\payload\dist\cli.js"
$this = $MyInvocation.MyCommand.Path
$repo = (Resolve-Path (Join-Path (Split-Path $this -Parent) "..\..")).Path
Set-Location $repo
& node $cli @Args
exit $LASTEXITCODE
