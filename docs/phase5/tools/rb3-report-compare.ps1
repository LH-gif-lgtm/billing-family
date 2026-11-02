$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB3-Gate\Billing'
. "$PSScriptRoot\f1-common.ps1"
$reportNav = B '6LSi5Yqh5YiG5p6Q'
$reportTitle = B '5LiT5Lia5oql6KGo'
$lastMonth = B '5LiK5pyI'
$yearAgo = B '6L6D5Y675bm05ZCM5pyf'
Start-App
[void](Login-As '' '482913' (B '5a625bqt5oiQ5ZGY55m75b2V'))
Activate-App
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Activate-App
Invoke-Or-Press (Find-Name (Root) $reportNav 'ControlType.Button')
Start-Sleep -Seconds 4
[void](Wait-Name $reportTitle 15)
Activate-App
Capture-Window 'rb3-report-before-compare.png'
$combos = @(); foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.ComboBox') { $combos += $n } }
$combos = $combos | Sort-Object { $_.Current.BoundingRectangle.X }
Write-Output "COMBOS=$($combos.Count)"
Select-ComboItem $combos[0] $lastMonth
Start-Sleep -Seconds 3
Activate-App
Capture-Window 'rb3-report-last-month.png'
Select-ComboItem $combos[1] $yearAgo
Start-Sleep -Seconds 3
Activate-App
Capture-Window 'rb3-report-year-over-year.png'
Write-Output 'RB3_REPORT_COMPARE_DONE'
