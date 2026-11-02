$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-Final-Quality-Gate-Fixed4\Billing'
. "$PSScriptRoot\f1-common.ps1"
Activate-App
$combos = @()
foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.ComboBox') { $combos += $n } }
Write-Output "COMBOS=$($combos.Count)"
for ($i=0; $i -lt $combos.Count; $i++) {
  $b = $combos[$i].Current.BoundingRectangle
  Write-Output "COMBO[$i] RECT=$([int]$b.X),$([int]$b.Y),$([int]$b.Width),$([int]$b.Height) NAME='$($combos[$i].Current.Name)'"
}
$cat = $combos[0]
$cat.GetCurrentPattern([System.Windows.Automation.ExpandCollapsePattern]::Pattern).Expand()
Start-Sleep -Seconds 1
Dump-Names 400 | Out-File -Encoding utf8 "$PSScriptRoot\f1-last-dump.txt"
Write-Output 'COMBO_EXPANDED'
