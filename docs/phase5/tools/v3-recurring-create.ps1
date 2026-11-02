$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB5-Gate\Billing'
. "$PSScriptRoot\f1-common.ps1"
$create = B '5Yib5bu6'
$category = B '54mp5Lia'
Activate-App
$dlg = $null
foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Window' -and $n.Current.Name -eq (B '5paw5aKe5Zu65a6a6LSm5Y2V')) { $dlg=$n; break } }
if ($null -eq $dlg) { throw 'recurring dialog missing' }
$d=$dlg.Current.BoundingRectangle
$edits=@(); $combos=@()
foreach ($n in (All (Root))) {
  $b=$n.Current.BoundingRectangle
  if ($b.X -ge $d.X -and $b.X -le ($d.X+$d.Width) -and $b.Y -ge $d.Y -and $b.Y -le ($d.Y+$d.Height)) {
    if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Edit') { $edits += $n }
    if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.ComboBox') { $combos += $n }
  }
}
$edits = $edits | Sort-Object { $_.Current.BoundingRectangle.Y }
$combos = $combos | Sort-Object { $_.Current.BoundingRectangle.Y }
Write-Output "EDITS=$($edits.Count) COMBOS=$($combos.Count)"
Set-UiValue $edits[0] (B 'VjPlm7rlrprniankuJrotLk=')
Set-UiValue $edits[1] '200.00'
Select-ComboItem $combos[2] $category
Start-Sleep -Milliseconds 800
Capture-Window 'v3-recurring-filled.png'
Click-Ui (Find-Name (Root) $create 'ControlType.Button')
Start-Sleep -Seconds 4
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Activate-App
Capture-Window 'v3-recurring-created.png'
Write-Output 'V3_RECURRING_CREATE_DONE'
