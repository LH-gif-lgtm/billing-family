$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB5-Gate\Billing'
. "$PSScriptRoot\f1-common.ps1"
$entry = B '6K6w5LiA56yU'
$buyFood = B '5Lmw6I+c'
$save = B '5L+d5a2Y'
$private = B 'QueahOengeaIv+mSsQ=='
Start-App
[void](Login-As (B '6aqM5pS25oiQ5ZGYQg==') '135790' (B '5a625bqt5oiQ5ZGY55m75b2V'))
Activate-App
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Invoke-Or-Press (Find-Name (Root) $entry 'ControlType.Button')
Start-Sleep -Seconds 2
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Activate-App
$edits=@(); $combos=@()
foreach ($n in (All (Root))) {
  if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Edit') { $edits += $n }
  if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.ComboBox') { $combos += $n }
}
$edits = $edits | Sort-Object { $_.Current.BoundingRectangle.Y }
$combos = $combos | Sort-Object { $_.Current.BoundingRectangle.Y }
Set-UiValue $edits[0] '33.00'
Click-Ui (Find-Like (Root) $buyFood 'ControlType.Button')
Select-ComboItem $combos[1] $private
Start-Sleep -Milliseconds 700
Capture-Window 'v3-private-txn-filled.png'
Focus-Press (Find-Name (Root) $save 'ControlType.Button') ' '
Start-Sleep -Seconds 3
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Activate-App
Capture-Window 'v3-private-txn-saved.png'
Write-Output 'V3_PRIVATE_TXN_DONE'
