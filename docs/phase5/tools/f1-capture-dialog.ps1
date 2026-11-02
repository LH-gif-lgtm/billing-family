param([string]$TitleBase64, [string]$OutName)
$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-Final-Quality-Gate-Fixed4\Billing'
. "$PSScriptRoot\f1-common.ps1"
Add-Type @"
using System;
using System.Text;
using System.Collections.Generic;
using System.Runtime.InteropServices;
public static class W32CapDlg {
  public delegate bool EnumWindowsProc(IntPtr h, IntPtr l);
  [DllImport("user32.dll")] static extern bool EnumWindows(EnumWindowsProc cb, IntPtr l);
  [DllImport("user32.dll")] static extern bool IsWindowVisible(IntPtr h);
  [DllImport("user32.dll")] static extern int GetWindowText(IntPtr h, StringBuilder s, int n);
  [DllImport("user32.dll")] static extern uint GetWindowThreadProcessId(IntPtr h, out uint pid);
  [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr h);
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out RECT r);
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
$wanted = B $TitleBase64
$p = Get-Process Billing -ErrorAction SilentlyContinue | Where-Object { $_.MainWindowHandle -ne 0 } | Select-Object -First 1
if ($null -eq $p) { throw 'no Billing' }
$shell = New-Object -ComObject WScript.Shell
[void]$shell.AppActivate($p.Id)
Start-Sleep -Milliseconds 500
foreach ($h in [W32CapDlg]::List([uint32]$p.Id)) {
    if ([W32CapDlg]::Title($h) -ne $wanted) { continue }
    [void][W32CapDlg]::SetForegroundWindow($h)
    Start-Sleep -Milliseconds 500
    $r = New-Object W32CapDlg+RECT
    [void][W32CapDlg]::GetWindowRect($h, [ref]$r)
    $bmp = New-Object System.Drawing.Bitmap ($r.Right-$r.Left), ($r.Bottom-$r.Top)
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.CopyFromScreen($r.Left, $r.Top, 0, 0, $bmp.Size)
    $path = Join-Path $script:ShotDir $OutName
    $bmp.Save($path, [System.Drawing.Imaging.ImageFormat]::Png)
    $g.Dispose(); $bmp.Dispose()
    Write-Output "DIALOG_RECT=$($r.Left),$($r.Top),$($r.Right),$($r.Bottom) PATH=$path"
    exit 0
}
Write-Output "NOT_FOUND=$wanted"
