$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB3-Gate\Billing'
. "$PSScriptRoot\f1-common.ps1"
$print = B '5omT5Y2w'
$reportNav = B '6LSi5Yqh5YiG5p6Q'
$reportTitle = B '5LiT5Lia5oql6KGo'
Start-App
[void](Login-As '' '482913' (B '5a625bqt5oiQ5ZGY55m75b2V'))
Activate-App
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Invoke-Or-Press (Find-Name (Root) $reportNav 'ControlType.Button')
Start-Sleep -Seconds 4
[void](Wait-Name $reportTitle 15)
Activate-App
Click-Ui (Find-Name (Root) $print 'ControlType.Button')
Start-Sleep -Seconds 2
& "$PSScriptRoot\f1-capture-dialog.ps1" '5omT5Y2w5oql6KGo' 'rb2-print-scope-dialog.png' | Out-Null
[System.Windows.Forms.SendKeys]::SendWait('{ENTER}')
Start-Sleep -Seconds 3
Capture-Window 'rb2-print-preview-overview.png'
& "$PSScriptRoot\f1-close-dialog.ps1" '5omT5Y2w6aKE6KeIIC0gQmlsbGluZyDotKLliqHmgLvop4g=' | Out-Null
Write-Output 'RB2_SCOPE_CAPTURE_DONE'
