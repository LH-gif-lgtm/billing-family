$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB3-Gate\Billing'
. "$PSScriptRoot\f1-common.ps1"
$root = Root
$dlg = $null
foreach ($n in (All $root)) {
    if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Window' -and $n.Current.Name -eq (B '5paw5aKe6LSm5oi3')) { $dlg = $n; break }
}
if ($null -eq $dlg) { throw 'account dialog node missing' }
$d = $dlg.Current.BoundingRectangle
Write-Output "DIALOG=$([int]$d.X),$([int]$d.Y),$([int]$d.Width),$([int]$d.Height)"
$i = 0
foreach ($n in (All $root)) {
    $b = $n.Current.BoundingRectangle
    if ($b.X -ge $d.X - 2 -and $b.X -le ($d.X + $d.Width + 2) -and $b.Y -ge $d.Y - 2 -and $b.Y -le ($d.Y + $d.Height + 2)) {
        $t = $n.Current.ControlType.ProgrammaticName
        if ($t -in @('ControlType.Edit','ControlType.ComboBox','ControlType.Button','ControlType.Text')) {
            Write-Output ("{0}|{1}|{2}|{3},{4},{5},{6}" -f $t, ($n.Current.Name -replace "`r?`n",'/'), $n.Current.AutomationId, [int]$b.X, [int]$b.Y, [int]$b.Width, [int]$b.Height)
            $i++
        }
    }
}
Write-Output "COUNT=$i"
