$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
Add-Type @"
using System;
using System.Runtime.InteropServices;
public static class W32Cap {
  [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out RECT r);
  [DllImport("user32.dll")] public static extern bool IsIconic(IntPtr h);
  [DllImport("user32.dll")] public static extern bool ShowWindow(IntPtr h, int cmd);
  [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr h);
  [StructLayout(LayoutKind.Sequential)] public struct RECT { public int Left,Top,Right,Bottom; }
}
"@
[void][W32Cap]::SetProcessDPIAware()
$name = $args[0]
$out = 'C:\Users\L.L\Desktop\billing\docs\screenshots\phase5-final-quality'
$w = Get-Process Billing -ErrorAction SilentlyContinue | Where-Object { $_.MainWindowHandle -ne 0 } | Select-Object -First 1
if ($null -eq $w) { throw 'no Billing window' }
if ([W32Cap]::IsIconic($w.MainWindowHandle)) { [void][W32Cap]::ShowWindow($w.MainWindowHandle, 9) }
[void][W32Cap]::SetForegroundWindow($w.MainWindowHandle)
Start-Sleep -Milliseconds 800
$r = New-Object W32Cap+RECT
[void][W32Cap]::GetWindowRect($w.MainWindowHandle, [ref]$r)
Write-Output "RECT=$($r.Left),$($r.Top),$($r.Right),$($r.Bottom) TITLE=$($w.MainWindowTitle)"
$bmp = New-Object System.Drawing.Bitmap ($r.Right - $r.Left), ($r.Bottom - $r.Top)
$g = [System.Drawing.Graphics]::FromImage($bmp)
$g.CopyFromScreen($r.Left, $r.Top, 0, 0, $bmp.Size)
$bmp.Save((Join-Path $out $name), [System.Drawing.Imaging.ImageFormat]::Png)
$g.Dispose(); $bmp.Dispose()
Write-Output "CAPTURE=$name"
