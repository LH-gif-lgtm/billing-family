$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB5-Gate\Billing'
. "$PSScriptRoot\f1-common.ps1"
Add-Type @"
using System;
using System.Text;
using System.Collections.Generic;
using System.Runtime.InteropServices;
public static class W32Guard {
  public delegate bool EnumWindowsProc(IntPtr h, IntPtr l);
  [DllImport("user32.dll")] static extern bool EnumWindows(EnumWindowsProc cb, IntPtr l);
  [DllImport("user32.dll")] static extern bool IsWindowVisible(IntPtr h);
  [DllImport("user32.dll")] static extern int GetWindowText(IntPtr h, StringBuilder s, int n);
  [DllImport("user32.dll")] static extern uint GetWindowThreadProcessId(IntPtr h, out uint pid);
  public static List<string> Titles(uint wanted) {
    var result = new List<string>();
    EnumWindows((h,l) => { uint pid; GetWindowThreadProcessId(h, out pid);
      if (pid == wanted && IsWindowVisible(h)) { var sb=new StringBuilder(512); GetWindowText(h,sb,512); result.Add(sb.ToString()); }
      return true; }, IntPtr.Zero);
    return result;
  }
}
"@
$reportNav = B '6LSi5Yqh5YiG5p6Q'
$reportTitle = B '5LiT5Lia5oql6KGo'
$print = B '5omT5Y2w'
$profile = B '5Liq5Lq65Lit5b+D'
$logout = B '6YCA5Ye65b2T5YmN6Lqr5Lu9'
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
[System.Windows.Forms.SendKeys]::SendWait('{ENTER}')
Start-Sleep -Seconds 3
Capture-Window 'rb5-preview-before-logout.png'
$p = Get-Process Billing | Where-Object { $_.MainWindowHandle -ne 0 } | Select-Object -First 1
$before = [W32Guard]::Titles([uint32]$p.Id)
Write-Output "PREVIEW_BEFORE=$([bool]($before -match '打印预览'))"
# Close/leave preview so the main window is usable, then log out.
& "$PSScriptRoot\f1-close-dialog.ps1" '5omT5Y2w6aKE6KeIIC0gQmlsbGluZyDotKLliqHmgLvop4g=' | Out-Null
Start-Sleep -Seconds 1
# Reopen preview, then log out while it is open.
Activate-App
Click-Ui (Find-Name (Root) $print 'ControlType.Button')
Start-Sleep -Seconds 2
[System.Windows.Forms.SendKeys]::SendWait('{ENTER}')
Start-Sleep -Seconds 3
Activate-App
Click-Ui (Find-Name (Root) $profile 'ControlType.Button')
Start-Sleep -Seconds 2
Click-Ui (Find-Name (Root) $logout 'ControlType.Button')
Start-Sleep -Seconds 4
$p2 = Get-Process Billing -ErrorAction SilentlyContinue | Where-Object { $_.MainWindowHandle -ne 0 } | Select-Object -First 1
$after = if ($null -eq $p2) { @() } else { [W32Guard]::Titles([uint32]$p2.Id) }
Write-Output "PREVIEW_AFTER=$([bool]($after -match '打印预览'))"
Write-Output "AFTER_TITLES=$($after -join ' | ')"
Capture-Window 'rb5-preview-after-logout.png'
Write-Output 'RB5_PREVIEW_GUARD_DONE'
