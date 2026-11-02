$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB5-Gate\Billing'
. "$PSScriptRoot\f1-common.ps1"
$add = B '77yLIOiuvue9rumihOeulw=='
$save = B '5L+d5a2Y'
$category = B '6aSQ6aWuIC8g5Lmw6I+c'
Activate-App
Click-Ui (Find-Like (Root) $add 'ControlType.Button')
Start-Sleep -Seconds 2
$dlg = $null
foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Window' -and $n.Current.Name -eq (B '6K6+572u6aKE566X')) { $dlg=$n; break } }
if ($null -eq $dlg) { throw 'budget dialog missing' }
$d=$dlg.Current.BoundingRectangle
$combos=@(); $edits=@()
foreach ($n in (All (Root))) {
  $b=$n.Current.BoundingRectangle
  if ($b.X -ge $d.X -and $b.X -le ($d.X+$d.Width) -and $b.Y -ge $d.Y -and $b.Y -le ($d.Y+$d.Height)) {
    if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.ComboBox') { $combos += $n }
    if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Edit') { $edits += $n }
  }
}
$combos = $combos | Sort-Object { $_.Current.BoundingRectangle.Y }
$edits = $edits | Sort-Object { $_.Current.BoundingRectangle.Y }
Select-ComboItem $combos[0] $category
Set-UiValue $edits[0] '500.00'
Start-Sleep -Milliseconds 600
Capture-Window 'v3-budget-category-filled.png'
Click-Ui (Find-Name (Root) $save 'ControlType.Button')
Start-Sleep -Seconds 4
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Activate-App
Capture-Window 'v3-budget-category-saved.png'
Write-Output 'V3_BUDGET_CATEGORY_DONE'
