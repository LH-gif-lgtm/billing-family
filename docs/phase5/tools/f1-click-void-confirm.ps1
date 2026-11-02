$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-Final-Quality-Gate-Fixed4\Billing'
. "$PSScriptRoot\f1-common.ps1"
Add-Type @"
using System;
using System.Text;
using System.Collections.Generic;
using System.Runtime.InteropServices;
public static class W32VoidClick {
  public delegate bool EnumWindowsProc(IntPtr h, IntPtr l);
  [DllImport("user32.dll")] static extern bool EnumWindows(EnumWindowsProc cb, IntPtr l);
  [DllImport("user32.dll")] static extern bool IsWindowVisible(IntPtr h);
  [DllImport("user32.dll")] static extern int GetWindowText(IntPtr h, StringBuilder s, int n);
  [DllImport("user32.dll")] static extern uint GetWindowThreadProcessId(IntPtr h, out uint pid);
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out RECT r);
  [DllImport("user32.dll")] public static extern bool SetCursorPos(int x, int y);
  [DllImport("user32.dll")] public static extern void mouse_event(uint flags, uint dx, uint dy, uint data, UIntPtr extra);
  [StructLayout(LayoutKind.Sequential)] public struct RECT { public int Left,Top,Right,Bottom; }
  public static List<IntPtr> List(uint wanted) {
    var result = new List<IntPtr>();
    EnumWindows((h,l) => { uint pid; GetWindowThreadProcessId(h, out pid);
      if (pid == wanted && IsWindowVisible(h)) result.Add(h); return true; }, IntPtr.Zero);
    return result;
  }
  public static string Title(IntPtr h) { var sb = new StringBuilder(512); GetWindowText(h, sb, 512); return sb.ToString(); }
}
"@
$title = B '5L2c5bqf6LSm5Y2V'
$p = Get-Process Billing -ErrorAction SilentlyContinue | Where-Object { $_.MainWindowHandle -ne 0 } | Select-Object -First 1
if ($null -eq $p) { throw 'no Billing' }
$shell = New-Object -ComObject WScript.Shell
[void]$shell.AppActivate($p.Id)
Start-Sleep -Milliseconds 400
foreach ($h in [W32VoidClick]::List([uint32]$p.Id)) {
    if ([W32VoidClick]::Title($h) -ne $title) { continue }
    Force-Foreground $h
    Start-Sleep -Milliseconds 500
    $r = New-Object W32VoidClick+RECT
    [void][W32VoidClick]::GetWindowRect($h, [ref]$r)
    $x = [int]($r.Left + ($r.Right - $r.Left) * 0.705)
    $y = [int]($r.Top + ($r.Bottom - $r.Top) * 0.88)
    Write-Output "DIALOG=$($r.Left),$($r.Top),$($r.Right),$($r.Bottom) CLICK=$x,$y"
    [void][W32VoidClick]::SetCursorPos($x, $y)
    Start-Sleep -Milliseconds 300
    for ($i = 0; $i -lt 2; $i++) {
        [W32VoidClick]::mouse_event(0x0002, 0, 0, 0, [UIntPtr]::Zero)
        Start-Sleep -Milliseconds 100
        [W32VoidClick]::mouse_event(0x0004, 0, 0, 0, [UIntPtr]::Zero)
        Start-Sleep -Milliseconds 500
    }
    Start-Sleep -Seconds 1
    Write-Output 'VOID_CONFIRM_CLICKED'
    exit 0
}
Write-Output 'VOID_DIALOG_NOT_FOUND'
