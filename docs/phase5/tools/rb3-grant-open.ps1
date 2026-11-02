$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB3-Gate\Billing'
. "$PSScriptRoot\f1-common.ps1"
$family = B '5a625bqt5Lit5b+D'
$grantTab = B '6ZqQ56eB5o6I5p2D'
Start-App
[void](Login-As (B '6aqM5pS25oiQ5ZGYQg==') '135790' (B '5a625bqt5oiQ5ZGY55m75b2V'))
Activate-App
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Invoke-Or-Press (Find-Name (Root) $family 'ControlType.Button')
Start-Sleep -Seconds 3
Activate-App
Click-Ui (Find-Name (Root) $grantTab 'ControlType.TabItem')
Start-Sleep -Seconds 2
Activate-App
Capture-Window 'rb3-grant-tab.png'
$combos = @(); foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.ComboBox') { $combos += $n } }
$combos = $combos | Sort-Object { $_.Current.BoundingRectangle.Y }
Write-Output "COMBOS=$($combos.Count)"
foreach ($c in $combos) { $b=$c.Current.BoundingRectangle; Write-Output "COMBO=$([int]$b.X),$([int]$b.Y),$([int]$b.Width),$([int]$b.Height)" }
Write-Output 'RB3_GRANT_OPEN'
