$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-Final-Quality-Gate-Fixed4\Billing'
. "$PSScriptRoot\f1-common.ps1"
$shell = New-Object -ComObject WScript.Shell
$w = Get-Win
$activated = $shell.AppActivate($w.Id)
Write-Output "APP_ACTIVATE=$activated"
Start-Sleep -Milliseconds 600
$root = Root
try { $root.SetFocus(); Write-Output 'ROOT_FOCUS=OK' } catch { Write-Output "ROOT_FOCUS_FAIL=$($_.Exception.Message)" }
Start-Sleep -Milliseconds 500
$txn = B '6LSm5Y2V'
Focus-Press (Find-Name (Root) $txn 'ControlType.Button') ' '
Start-Sleep -Seconds 3
Capture-Window 'f1-13-nav-test.png'
$has = $false
foreach ($n in (All (Root))) { if ($n.Current.Name -eq (B '6LSm5Y2V566h55CG')) { $has = $true; break } }
Write-Output "TXN_PAGE=$has"
Write-Output 'NAV_TEST_DONE'
