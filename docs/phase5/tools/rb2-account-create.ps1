$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB3-Gate\Billing'
. "$PSScriptRoot\f1-common.ps1"
$dlgName = B '5paw5aKe6LSm5oi3'
$create = B '5Yib5bu6'
$family = B '5a625bqt5Y+v6KeB77yI5a625bqt5oiQ5ZGY5Y+v5p+l55yL77yJ'
Activate-App
$dlg = $null
foreach ($n in (All (Root))) {
    if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Window' -and $n.Current.Name -eq $dlgName) { $dlg = $n; break }
}
if ($null -eq $dlg) { throw 'account dialog missing' }
$d = $dlg.Current.BoundingRectangle
$edits = @(); $combos = @()
foreach ($n in (All (Root))) {
    $b = $n.Current.BoundingRectangle
    if ($b.X -ge $d.X - 2 -and $b.X -le ($d.X + $d.Width + 2) -and $b.Y -ge $d.Y - 2 -and $b.Y -le ($d.Y + $d.Height + 2)) {
        if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Edit') { $edits += $n }
        if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.ComboBox') { $combos += $n }
    }
}
$edits = $edits | Sort-Object { $_.Current.BoundingRectangle.Y }
$combos = $combos | Sort-Object { $_.Current.BoundingRectangle.Y }
Write-Output "EDITS=$($edits.Count) COMBOS=$($combos.Count)"
Set-UiValue $edits[0] (B 'R1VJ5a625bqt6LSm5oi3')
Select-ComboItem $combos[1] $family
Start-Sleep -Milliseconds 800
Capture-Window 'rb2-account-filled.png'
Click-Ui (Find-Name (Root) $create 'ControlType.Button')
Start-Sleep -Seconds 4
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Activate-App
Capture-Window 'rb2-account-created.png'
Write-Output 'RB2_ACCOUNT_CREATE_DONE'
