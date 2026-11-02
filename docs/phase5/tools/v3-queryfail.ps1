$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\V3-QueryFail\Billing'
. "$PSScriptRoot\f1-common.ps1"
$refresh = B '5Yi35paw5pWw5o2u'
Start-App
[void](Login-As '' '482913' (B '5a625bqt5oiQ5ZGY55m75b2V'))
Activate-App
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Capture-Window 'v3-queryfail-before.png'
$db = Join-Path $script:AppRoot 'data\billing.db'
& python -c "import sys; p=sys.argv[1]; f=open(p,'r+b'); f.write(b'NOT_A_SQLITE_DB!'); f.flush(); f.close()" $db
Start-Sleep -Milliseconds 500
Activate-App
Click-Ui (Find-Name (Root) $refresh 'ControlType.Button')
Start-Sleep -Seconds 5
Activate-App
Capture-Window 'v3-queryfail-result.png'
Write-Output 'V3_QUERYFAIL_DONE'
