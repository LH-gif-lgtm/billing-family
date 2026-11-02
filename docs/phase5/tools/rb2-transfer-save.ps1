$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB3-Gate\Billing'
. "$PSScriptRoot\f1-common.ps1"
$cash = B '5a625bqt546w6YeR'
$save = B '5L+d5a2Y'
Activate-App
$amount = $null
foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Edit') { $amount = $n; break } }
Set-UiValue $amount '100.00'
$combos = @(); foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.ComboBox') { $combos += $n } }
$combos = $combos | Sort-Object { $_.Current.BoundingRectangle.Y }
Write-Output "COMBOS=$($combos.Count)"
Select-ComboItem $combos[1] $cash
Start-Sleep -Milliseconds 700
Capture-Window 'rb2-transfer-filled.png'
Focus-Press (Find-Name (Root) $save 'ControlType.Button') ' '
Start-Sleep -Seconds 3
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Activate-App
Capture-Window 'rb2-transfer-saved.png'
Write-Output 'RB2_TRANSFER_SAVE_DONE'
