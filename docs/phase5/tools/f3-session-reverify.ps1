$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-Final-Quality-Gate-Fixed4\Billing'
. "$PSScriptRoot\f1-common.ps1"
$entry = B '6K6w5LiA56yU'
$buyFood = B '5Lmw6I+c'
$cash = B '5a625bqt546w6YeR'
$save = B '5L+d5a2Y'
Activate-App
Invoke-Or-Press (Find-Name (Root) $entry 'ControlType.Button')
Start-Sleep -Seconds 2
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Activate-App
$amount = $null
foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Edit') { $amount = $n; break } }
if ($null -eq $amount) { throw 'amount missing' }
Set-UiValue $amount '12.34'
Click-Ui (Find-Like (Root) $buyFood 'ControlType.Button')
Click-Ui (Find-Like (Root) $cash 'ControlType.Button')
Focus-Press (Find-Name (Root) $save 'ControlType.Button') ' '
Start-Sleep -Seconds 3
Capture-Window 'f3-session-reverify.png'
& "$PSScriptRoot\f1-close-dialog.ps1" '5YaN5qyh6aqM6K+B6Lqr5Lu9' | Out-Null
Write-Output 'F3_SESSION_REVERIFY_DONE'
