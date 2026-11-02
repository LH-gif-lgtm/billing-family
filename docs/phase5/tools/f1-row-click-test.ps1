$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-Final-Quality-Gate-Fixed4\Billing'
. "$PSScriptRoot\f1-common.ps1"
$txnNav = B '6LSm5Y2V'
$reset = B '6YeN572u'
$void = B '5L2c5bqf'
$rowName = B 'RjEgR1VJ5Y2I6aSQ'
Activate-App
Invoke-Or-Press (Find-Name (Root) $txnNav 'ControlType.Button')
Start-Sleep -Seconds 2
[void](Wait-Name (B '6LSm5Y2V566h55CG') 10)
Activate-App
Focus-Press (Find-Name (Root) $reset 'ControlType.Button') ' '
Start-Sleep -Seconds 2
Activate-App
[void](Wait-Name $rowName 10)
$row = Find-Like (Root) $rowName 'ControlType.DataItem'
if ($null -eq $row) { throw 'row missing' }
$b = $row.Current.BoundingRectangle
Write-Output "ROW_RECT=$([int]$b.X),$([int]$b.Y),$([int]$b.Width),$([int]$b.Height)"
Click-Ui $row
Start-Sleep -Seconds 1
$btn = Find-Name (Root) $void 'ControlType.Button'
Write-Output "VOID_EN_AFTER_CLICK=$($btn.Current.IsEnabled)"
Capture-Window 'f1-row-click-test.png'
Write-Output 'ROW_CLICK_TEST_DONE'
