# Restrict the ACL of the unicode-path sandbox data dir so the app's data-isolation
# check accepts it (mirrors Test-RcPortableAcceptance.ps1's Install-Deployment step):
# remove the app-generated Billing dir, then lock the LocalAppData root BEFORE first run.
# NOTE: avoid non-ASCII literals in this file (PS 5.1 reads BOM-less UTF-8 as ANSI);
# the unicode dir is discovered by enumeration instead.
$ErrorActionPreference = "Stop"
$unicodeRoot = (Get-ChildItem (Join-Path $PSScriptRoot "..\portable-unicode") -Directory |
    Select-Object -First 1).FullName
$data = Join-Path $unicodeRoot "data\LocalAppData"
if (-not (Test-Path $data)) { New-Item -ItemType Directory -Force -Path $data | Out-Null }
$billing = Join-Path $data "Billing"
if (Test-Path $billing) { Remove-Item -Recurse -Force $billing }
$account = "$env:USERDOMAIN\" + "$env:USERNAME" + ":(OI)(CI)F"
& icacls $data /inheritance:r /grant:r $account | Out-Null
Write-Output "ACL_SET $data"
