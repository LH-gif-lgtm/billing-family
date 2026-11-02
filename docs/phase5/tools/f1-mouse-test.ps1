$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-Final-Quality-Gate-Fixed4\Billing'
. "$PSScriptRoot\f1-common.ps1"
Add-Type @"
using System;
using System.Runtime.InteropServices;
public static class W32Mouse {
  [DllImport("user32.dll")] public static extern bool SetCursorPos(int x, int y);
  [DllImport("user32.dll")] public static extern bool GetCursorPos(out POINT p);
  [DllImport("user32.dll")] public static extern void mouse_event(uint flags, uint dx, uint dy, uint data, UIntPtr extra);
  [StructLayout(LayoutKind.Sequential)] public struct POINT { public int X; public int Y; }
}
"@
$overview = B '5oC76KeI'
Activate-App
$btn = Find-Name (Root) $overview 'ControlType.Button'
$b = $btn.Current.BoundingRectangle
$x = [int]($b.X + $b.Width/2); $y = [int]($b.Y + $b.Height/2)
Write-Output "TARGET=$x,$y RECT=$([int]$b.X),$([int]$b.Y),$([int]$b.Width),$([int]$b.Height)"
[void][W32Mouse]::SetCursorPos($x,$y)
Start-Sleep -Milliseconds 300
$p = New-Object W32Mouse+POINT
[void][W32Mouse]::GetCursorPos([ref]$p)
Write-Output "CURSOR=$($p.X),$($p.Y)"
[W32Mouse]::mouse_event(0x0002,0,0,0,[UIntPtr]::Zero)
Start-Sleep -Milliseconds 100
[W32Mouse]::mouse_event(0x0004,0,0,0,[UIntPtr]::Zero)
Start-Sleep -Seconds 3
Activate-App
Capture-Window 'f1-mouse-test.png'
Write-Output "ON_DASHBOARD=$($null -ne (Find-Name (Root) (B '5a625bqt6LSm5pys') 'ControlType.Text'))"
Write-Output 'MOUSE_TEST_DONE'
