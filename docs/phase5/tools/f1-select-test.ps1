$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-Final-Quality-Gate-Fixed4\Billing'
. "$PSScriptRoot\f1-common.ps1"
$void = B '5L2c5bqf'
$rowName = B 'RjEgR1VJ5Y2I6aSQ'
Activate-App
$row = Find-Like (Root) $rowName 'ControlType.DataItem'
if ($null -eq $row) { throw 'row missing' }
$row.SetFocus(); Start-Sleep -Milliseconds 500
[System.Windows.Forms.SendKeys]::SendWait(' ')
Start-Sleep -Milliseconds 800
$btn = Find-Name (Root) $void 'ControlType.Button'
Write-Output "VOID_EN_AFTER_SPACE=$($btn.Current.IsEnabled)"
# try mouse click on cell as fallback
if (-not $btn.Current.IsEnabled) {
    Click-Ui $row
    Start-Sleep -Milliseconds 800
    $btn = Find-Name (Root) $void 'ControlType.Button'
    Write-Output "VOID_EN_AFTER_MOUSE=$($btn.Current.IsEnabled)"
}
Write-Output 'SELECT_TEST_DONE'
