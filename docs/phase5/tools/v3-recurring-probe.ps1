$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB5-Gate\Billing'
. "$PSScriptRoot\f1-common.ps1"
$dlg = $null
foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Window' -and $n.Current.Name -eq (B '5paw5aKe5Zu65a6a6LSm5Y2V')) { $dlg=$n; break } }
if ($null -eq $dlg) { throw 'recurring dialog missing' }
$d=$dlg.Current.BoundingRectangle
foreach ($n in (All (Root))) {
  $b=$n.Current.BoundingRectangle
  if ($b.X -ge $d.X -and $b.X -le ($d.X+$d.Width) -and $b.Y -ge $d.Y -and $b.Y -le ($d.Y+$d.Height)) {
    $t=$n.Current.ControlType.ProgrammaticName
    if ($t -in @('ControlType.Edit','ControlType.ComboBox','ControlType.DatePicker','ControlType.Spinner','ControlType.Button','ControlType.CheckBox')) {
      Write-Output ("{0}|{1}|{2}|{3},{4},{5},{6}" -f $t,($n.Current.Name -replace "`r?`n",'/'),$n.Current.AutomationId,[int]$b.X,[int]$b.Y,[int]$b.Width,[int]$b.Height)
    }
  }
}
