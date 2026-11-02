$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-Final-Quality-Gate-Fixed4\Billing'
. "$PSScriptRoot\f1-common.ps1"
$buyFood = B '5Lmw6I+c'
$cash = B '5a625bqt546w6YeR'
$save = B '5L+d5a2Y'
Activate-App
$amount = $null
foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Edit') { $amount = $n; break } }
if ($null -eq $amount) { throw 'amount missing' }
Set-UiValue $amount '10.00'
Click-Ui (Find-Like (Root) $buyFood 'ControlType.Button')
Click-Ui (Find-Like (Root) $cash 'ControlType.Button')
Click-Ui (Find-Name (Root) $save 'ControlType.Button')
Start-Sleep -Seconds 3
Capture-Window 'f3-guest-write-denied.png'
& "$PSScriptRoot\f1-close-dialog.ps1" '5pON5L2c5aSx6LSl' | Out-Null
Write-Output 'F3_GUEST_WRITE_DONE'
