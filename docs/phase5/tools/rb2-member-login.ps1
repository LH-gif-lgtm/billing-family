$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB3-Gate\Billing'
. "$PSScriptRoot\f1-common.ps1"
$member = B 'R1VJ5oiQ5ZGYRQ=='
$next = B '5LiL5LiA5q2l'
$accountNav = B '6LSm5oi3'
$reportNav = B '6LSi5Yqh5YiG5p6Q'
Start-App
$login = Wait-AppWindow (B '5a625bqt5oiQ5ZGY55m75b2V') 40
Activate-App
$btn = Find-Like (Root) $member 'ControlType.Button'
if ($null -eq $btn) { throw 'member E button missing' }
Click-Ui $btn
Focus-Enter (Find-Name (Root) $next 'ControlType.Button')
Start-Sleep -Seconds 2
$edits = @(); foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Edit') { $edits += $n } }
Write-Output "PIN_EDITS=$($edits.Count)"
if ($edits.Count -lt 2) { throw 'setup PIN fields missing' }
$edits[0].SetFocus(); Start-Sleep -Milliseconds 300
[System.Windows.Forms.SendKeys]::SendWait('135791')
[System.Windows.Forms.SendKeys]::SendWait('{TAB}')
Start-Sleep -Milliseconds 300
[System.Windows.Forms.SendKeys]::SendWait('135791')
Start-Sleep -Milliseconds 300
[System.Windows.Forms.SendKeys]::SendWait('{ENTER}')
Start-Sleep -Seconds 6
Activate-App
Capture-Window 'rb2-member-dashboard.png'
Invoke-Or-Press (Find-Name (Root) $accountNav 'ControlType.Button')
Start-Sleep -Seconds 3
Activate-App
Capture-Window 'rb2-member-accounts.png'
$names = @(); foreach ($n in (All (Root))) { if ($n.Current.Name -ne '') { $names += $n.Current.Name } }
Write-Output "HAS_ADMIN_PRIVATE=$([bool]($names -match '管理员私房钱'))"
Invoke-Or-Press (Find-Name (Root) $reportNav 'ControlType.Button')
Start-Sleep -Seconds 4
Activate-App
Capture-Window 'rb2-member-report.png'
Write-Output 'RB2_MEMBER_LOGIN_DONE'
