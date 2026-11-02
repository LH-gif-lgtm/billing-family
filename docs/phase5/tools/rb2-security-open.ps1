$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB3-Gate\Billing'
. "$PSScriptRoot\f1-common.ps1"
$sec = B '5pWw5o2u5a6J5YWo'
Start-App
[void](Login-As '' '482913' (B '5a625bqt5oiQ5ZGY55m75b2V'))
Activate-App
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Invoke-Or-Press (Find-Name (Root) $sec 'ControlType.Button')
Start-Sleep -Seconds 3
[void](Wait-Name (B '57uZ5pys5Zyw6LSm5pys55WZ5LiA5p2h6YCA6Lev') 10)
Activate-App
Capture-Window 'rb2-security-page.png'
Dump-Names 260 | Out-File -Encoding utf8 "$PSScriptRoot\rb2-last-dump.txt"
Write-Output 'RB2_SECURITY_OPEN'
