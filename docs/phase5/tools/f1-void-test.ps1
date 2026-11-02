$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-Final-Quality-Gate-Fixed4\Billing'
. "$PSScriptRoot\f1-common.ps1"
$void = B '5L2c5bqf'
$rowName = B 'RjEgR1VJ5Y2I6aSQ'
Activate-App
$row = Find-Like (Root) $rowName 'ControlType.DataItem'
if ($null -eq $row) { throw 'row missing' }
Select-Item $row
Start-Sleep -Milliseconds 800
$btn = Find-Name (Root) $void 'ControlType.Button'
Write-Output "VOID_BTN=$($null -ne $btn) EN=$($btn.Current.IsEnabled)"
Invoke-Or-Press $btn
Start-Sleep -Seconds 2
Capture-Window 'f1-18-void-confirm.png'
Write-Output "WINDOWS_BEFORE=$((Get-Process Billing).Count)"
Write-Output 'VOID_TEST_DONE'
