$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\V3-DBReadOnly\Billing'
. "$PSScriptRoot\f1-common.ps1"
$entry = B '6K6w5LiA56yU'
$buyFood = B '5Lmw6I+c'
$cash = B '5a625bqt546w6YeR'
$save = B '5L+d5a2Y'
Start-App
$w = $null
for ($i=0; $i -lt 30; $i++) {
  Start-Sleep -Milliseconds 500
  $w = Get-AppWindow
  if ($null -ne $w) { break }
}
if ($null -eq $w) { Write-Output 'NO_WINDOW'; exit 0 }
Write-Output "WINDOW=$($w.MainWindowTitle)"
[void](Login-As '' '482913' (B '5a625bqt5oiQ5ZGY55m75b2V'))
Activate-App
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Invoke-Or-Press (Find-Name (Root) $entry 'ControlType.Button')
Start-Sleep -Seconds 2
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Activate-App
$amount=$null; foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Edit') { $amount=$n; break } }
Set-UiValue $amount '1.00'
Click-Ui (Find-Like (Root) $buyFood 'ControlType.Button')
Click-Ui (Find-Like (Root) $cash 'ControlType.Button')
Focus-Press (Find-Name (Root) $save 'ControlType.Button') ' '
Start-Sleep -Seconds 4
Activate-App
Capture-Window 'v3-db-readonly.png'
Write-Output 'V3_READONLY_DONE'
