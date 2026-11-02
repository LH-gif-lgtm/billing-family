$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-Final-Quality-Gate-Fixed4\Billing'
. "$PSScriptRoot\f1-common.ps1"
Activate-App
$row = Find-Like (Root) '12,000' 'ControlType.DataItem'
if ($null -eq $row) { $row = Find-Like (Root) '+￥12,000.00' 'ControlType.DataItem' }
if ($null -eq $row) { throw '12000 row missing' }
Click-Ui $row
Start-Sleep -Seconds 1
foreach ($n in (All (Root))) {
    if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Button' -and $n.Current.Name -in @('作废','撤销作废','编辑')) {
        Write-Output "$($n.Current.Name)|$($n.Current.IsEnabled)"
    }
}
Write-Output 'BUTTON_STATE_DONE'
