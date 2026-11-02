$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB5-Gate\Billing'
. "$PSScriptRoot\f1-common.ps1"
$entry = B '6K6w5LiA56yU'
$buyFood = B '5Lmw6I+c'
$cash = B '5a625bqt546w6YeR'
$save = B '5L+d5a2Y'
Start-App
[void](Login-As (B '6aqM5pS26K6/5a6iRA==') '112233' (B '5a625bqt5oiQ5ZGY55m75b2V'))
Activate-App
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Invoke-Or-Press (Find-Name (Root) $entry 'ControlType.Button')
Start-Sleep -Seconds 2
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Activate-App
$amount = $null; foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Edit') { $amount = $n; break } }
Set-UiValue $amount '5.00'
Click-Ui (Find-Like (Root) $buyFood 'ControlType.Button')
Click-Ui (Find-Like (Root) $cash 'ControlType.Button')
$saveBtn = Find-Name (Root) $save 'ControlType.Button'
Write-Output "SAVE_ENABLED=$($saveBtn.Current.IsEnabled)"
Focus-Press $saveBtn ' '
Start-Sleep -Seconds 3
Activate-App
Capture-Window 'rb5-guest-write-denied.png'
Write-Output 'RB5_GUEST_WRITE_DONE'
