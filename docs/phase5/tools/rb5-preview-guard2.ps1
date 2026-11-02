$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB5-Gate\Billing'
. "$PSScriptRoot\f1-common.ps1"
Add-Type @"
using System;
using System.Text;
using System.Collections.Generic;
using System.Runtime.InteropServices;
public static class W32Guard2 {
  public delegate bool EnumWindowsProc(IntPtr h, IntPtr l);
  [DllImport("user32.dll")] static extern bool EnumWindows(EnumWindowsProc cb, IntPtr l);
  [DllImport("user32.dll")] static extern bool IsWindowVisible(IntPtr h);
  [DllImport("user32.dll")] static extern int GetWindowText(IntPtr h, StringBuilder s, int n);
  [DllImport("user32.dll")] static extern uint GetWindowThreadProcessId(IntPtr h, out uint pid);
  [DllImport("user32.dll")] public static extern bool ShowWindow(IntPtr h, int cmd);
  public static List<IntPtr> Windows(uint wanted) {
    var result = new List<IntPtr>();
    EnumWindows((h,l) => { uint pid; GetWindowThreadProcessId(h, out pid);
      if (pid == wanted && IsWindowVisible(h)) result.Add(h); return true; }, IntPtr.Zero);
    return result;
  }
  public static string Title(IntPtr h) { var sb=new StringBuilder(512); GetWindowText(h,sb,512); return sb.ToString(); }
}
"@
$logout = B '6YCA5Ye65b2z5YmN6Lqr5Lu9'
$p = Get-Process Billing | Where-Object { $_.MainWindowHandle -ne 0 } | Select-Object -First 1
$preview = $null
foreach ($h in [W32Guard2]::Windows([uint32]$p.Id)) {
    if ([W32Guard2]::Title($h) -like '*打印预览*') { $preview = $h }
}
Write-Output "PREVIEW_HWND=$preview"
if ($null -ne $preview) { [void][W32Guard2]::ShowWindow($preview, 6) }
Start-Sleep -Seconds 1
Activate-App
Click-Ui (Find-Name (Root) $logout 'ControlType.Button')
Start-Sleep -Seconds 4
$p2 = Get-Process Billing -ErrorAction SilentlyContinue | Where-Object { $_.MainWindowHandle -ne 0 } | Select-Object -First 1
$titles = if ($null -eq $p2) { @() } else { [W32Guard2]::Windows([uint32]$p2.Id) | ForEach-Object { [W32Guard2]::Title($_) } }
Write-Output "AFTER_TITLES=$($titles -join ' | ')"
Write-Output "PREVIEW_AFTER=$([bool]($titles -match '打印预览'))"
Write-Output 'RB5_PREVIEW_GUARD2_DONE'
