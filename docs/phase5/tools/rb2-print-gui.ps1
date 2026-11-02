$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB3-Gate\Billing'
. "$PSScriptRoot\f1-common.ps1"
$loginTitle = B '5a625bqt5oiQ5ZGY55m75b2V'
$reportNav = B '6LSi5Yqh5YiG5p6Q'
$print = B '5omT5Y2w'
$overviewPreview = B '5omT5Y2w6aKE6KeIIC0gQmlsbGluZyDotKLliqHmgLvop4g='
$fullPreview = B '5omT5Y2w6aKE6KeIIC0gQmlsbGluZyDlrozmlbTmiqXlkYrvvIjlhajpg6jpobXnrb7vvIk='

Start-App
[void](Login-As '' '482913' $loginTitle)
Activate-App
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Invoke-Or-Press (Find-Name (Root) $reportNav 'ControlType.Button')
Start-Sleep -Seconds 4
[void](Wait-Name (B '5LiT5Lia5oql6KGo') 15)
Activate-App
Capture-Window 'rb2-report-overview.png'

# Current tab print: default selection is current
Click-Ui (Find-Name (Root) $print 'ControlType.Button')
Start-Sleep -Seconds 2
Capture-Window 'rb2-print-scope-current.png'
[System.Windows.Forms.SendKeys]::SendWait('{ENTER}')
Start-Sleep -Seconds 3
Capture-Window 'rb2-print-preview-overview.png'
& "$PSScriptRoot\f1-close-dialog.ps1" '5omT5Y2w6aKE6KeIIC0gQmlsbGluZyDotKLliqHmgLvop4g=' | Out-Null
Start-Sleep -Seconds 1
Activate-App

# Full report: open dialog and choose the second choice
Click-Ui (Find-Name (Root) $print 'ControlType.Button')
Start-Sleep -Seconds 2
Capture-Window 'rb2-print-scope-full.png'
[System.Windows.Forms.SendKeys]::SendWait('{DOWN}{ENTER}')
Start-Sleep -Seconds 3
Capture-Window 'rb2-print-preview-full.png'
& "$PSScriptRoot\f1-close-dialog.ps1" '5omT5Y2w6aKE6KeIIC0gQmlsbGluZyDlrozmlbTmiqXlkYrvvIjlhajpg6jpobXnrYnvvIk=' | Out-Null
Start-Sleep -Seconds 1
Activate-App
Capture-Window 'rb2-after-print.png'
Write-Output 'RB2_PRINT_GUI_DONE'
