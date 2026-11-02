$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-Final-Quality-Gate-Fixed4\Billing'
. "$PSScriptRoot\f1-common.ps1"
$entry = B '6K6w5LiA56yU'
$page = B '5b+r5o236K6w6LSm'
function OnEntry { $null -ne (Find-Name (Root) $page) }
Activate-App
$btn = Find-Name (Root) $entry 'ControlType.Button'
Write-Output "FOUND=$($null -ne $btn) PAT=$($btn.GetCurrentPattern([System.Windows.Automation.InvokePattern]::Pattern).GetType().Name)"
try { $btn.GetCurrentPattern([System.Windows.Automation.InvokePattern]::Pattern).Invoke(); Write-Output 'INVOKED' } catch { Write-Output "INVOKE_FAIL=$($_.Exception.Message)" }
Start-Sleep -Seconds 2
Write-Output "AFTER_INVOKE_ON_ENTRY=$(OnEntry)"
if (-not (OnEntry)) {
  Activate-App
  $btn = Find-Name (Root) $entry 'ControlType.Button'
  $btn.SetFocus(); Start-Sleep -Milliseconds 500
  [System.Windows.Forms.SendKeys]::SendWait(' ')
  Start-Sleep -Seconds 2
  Write-Output "AFTER_SPACE_ON_ENTRY=$(OnEntry)"
}
if (-not (OnEntry)) {
  Activate-App
  $btn = Find-Name (Root) $entry 'ControlType.Button'
  $btn.SetFocus(); Start-Sleep -Milliseconds 500
  [System.Windows.Forms.SendKeys]::SendWait('{ENTER}')
  Start-Sleep -Seconds 2
  Write-Output "AFTER_ENTER_ON_ENTRY=$(OnEntry)"
}
Capture-Window 'f1-entry-nav-attempt.png'
Write-Output 'OPEN_ENTRY_TEST_DONE'
