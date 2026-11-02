$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB3-Gate\Billing'
. "$PSScriptRoot\f1-common.ps1"
$entry = B '6K6w5LiA56yU'
$transfer = B '6L2s6LSm'
Start-App
[void](Login-As '' '482913' (B '5a625bqt5oiQ5ZGY55m75b2V'))
Activate-App
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Invoke-Or-Press (Find-Name (Root) $entry 'ControlType.Button')
Start-Sleep -Seconds 2
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Activate-App
Focus-Press (Find-Name (Root) $transfer 'ControlType.Button') ' '
Start-Sleep -Seconds 2
Activate-App
Capture-Window 'rb2-transfer-mode.png'
$edits=@(); $combos=@()
foreach ($n in (All (Root))) {
  if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Edit') { $edits += $n }
  if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.ComboBox') { $combos += $n }
}
Write-Output "EDITS=$($edits.Count) COMBOS=$($combos.Count)"
foreach ($c in $combos) { $b=$c.Current.BoundingRectangle; Write-Output "COMBO=$([int]$b.X),$([int]$b.Y),$([int]$b.Width),$([int]$b.Height)" }
Write-Output 'RB2_TRANSFER_OPEN'
