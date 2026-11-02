$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\V3-Phase4-Compat\Billing'
. "$PSScriptRoot\f1-common.ps1"
$next = B '5LiL5LiA5q2l'
$accountNav = B '6LSm5oi3'
$reportNav = B '6LSi5Yqh5YiG5p6Q'
$reportTitle = B '5LiT5Lia5oql6KGo'
$csv = B '5a+85Ye6IENTVg=='
$excel = B '5a+85Ye6IEV4Y2Vs'
Start-App
$login = Wait-AppWindow (B '5a625bqt5oiQ5ZGY55m75b2V') 40
Activate-App
Focus-Enter (Find-Name (Root) $next 'ControlType.Button')
Start-Sleep -Seconds 2
$edits=@(); foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Edit') { $edits += $n } }
Write-Output "SETUP_EDITS=$($edits.Count)"
$edits[0].SetFocus(); [System.Windows.Forms.SendKeys]::SendWait('482913')
[System.Windows.Forms.SendKeys]::SendWait('{TAB}')
Start-Sleep -Milliseconds 300
[System.Windows.Forms.SendKeys]::SendWait('482913')
[System.Windows.Forms.SendKeys]::SendWait('{ENTER}')
Start-Sleep -Seconds 7
Activate-App
Capture-Window 'v3-phase4-dashboard.png'
Invoke-Or-Press (Find-Name (Root) $accountNav 'ControlType.Button')
Start-Sleep -Seconds 3
Activate-App
Capture-Window 'v3-phase4-accounts.png'
Invoke-Or-Press (Find-Name (Root) $reportNav 'ControlType.Button')
Start-Sleep -Seconds 4
[void](Wait-Name $reportTitle 15)
Activate-App
Capture-Window 'v3-phase4-report.png'
Click-Ui (Find-Name (Root) $csv 'ControlType.Button')
Start-Sleep -Seconds 3
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Click-Ui (Find-Name (Root) $excel 'ControlType.Button')
Start-Sleep -Seconds 4
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Activate-App
Get-ChildItem (Join-Path $script:AppRoot 'export') -File | Sort-Object LastWriteTime -Descending | Select-Object -First 3 | ForEach-Object { Write-Output "EXPORT=$($_.FullName)|$($_.Length)" }
Write-Output 'V3_PHASE4_LOGIN_DONE'
