$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName UIAutomationClient
Add-Type -AssemblyName UIAutomationTypes
Add-Type -AssemblyName System.Windows.Forms
Add-Type -AssemblyName System.Drawing
Add-Type @"
using System;
using System.Runtime.InteropServices;
public static class W32AddExp {
  [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
  [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr h);
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out RECT r);
  [StructLayout(LayoutKind.Sequential)] public struct RECT { public int Left,Top,Right,Bottom; }
}
"@
[void][W32AddExp]::SetProcessDPIAware()
function B([string]$b) { [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($b)) }
$buyFood = B '5Lmw6I+c'
$cash = B '5a625bqt546w6YeR'
$save = B '5L+d5a2Y'
$out = 'C:\Users\L.L\Desktop\billing\docs\screenshots\phase5-final-quality'
$w = Get-Process Billing -ErrorAction SilentlyContinue | Where-Object { $_.MainWindowHandle -ne 0 } | Select-Object -First 1
if ($null -eq $w) { throw 'no Billing window' }
[void][W32AddExp]::SetForegroundWindow($w.MainWindowHandle)
function Root { [System.Windows.Automation.AutomationElement]::FromHandle($w.MainWindowHandle) }
function All($r) { $r.FindAll([System.Windows.Automation.TreeScope]::Descendants, [System.Windows.Automation.Condition]::TrueCondition) }
function Find-Name($r, [string]$name, [string]$type = '') { foreach ($n in (All $r)) { if ($n.Current.Name -eq $name -and ($type -eq '' -or $n.Current.ControlType.ProgrammaticName -eq $type)) { return $n } }; return $null }
function Press($n) { $n.SetFocus(); Start-Sleep -Milliseconds 350; [System.Windows.Forms.SendKeys]::SendWait(' '); Start-Sleep -Milliseconds 1000 }
function Capture([string]$name) {
  $r = New-Object W32AddExp+RECT
  [void][W32AddExp]::GetWindowRect($w.MainWindowHandle, [ref]$r)
  $bmp = New-Object System.Drawing.Bitmap ($r.Right - $r.Left), ($r.Bottom - $r.Top)
  $g = [System.Drawing.Graphics]::FromImage($bmp)
  $g.CopyFromScreen($r.Left, $r.Top, 0, 0, $bmp.Size)
  $bmp.Save((Join-Path $out $name), [System.Drawing.Imaging.ImageFormat]::Png)
  $g.Dispose(); $bmp.Dispose()
  Write-Output "CAPTURE=$name"
}
$root = Root
$amount = Find-Name $root '' 'ControlType.Edit'
if ($null -eq $amount) { throw 'amount missing' }
$amount.GetCurrentPattern([System.Windows.Automation.ValuePattern]::Pattern).SetValue('150.50')
Start-Sleep -Milliseconds 600
Press (Find-Name (Root) $buyFood 'ControlType.Button')
Press (Find-Name (Root) $cash 'ControlType.Button')
Capture 'f1-05-expense-filled.png'
$root = Root
$status = ''
foreach ($n in (All $root)) { if ($n.Current.Name -like '*还需要*' -or $n.Current.Name -like '*可以保存*') { $status = $n.Current.Name; break } }
Write-Output "FORM_STATUS=$status"
Press (Find-Name $root $save 'ControlType.Button')
Start-Sleep -Seconds 4
Capture 'f1-06-expense-saved.png'
$root = Root
$names = @()
foreach ($n in (All $root)) { if ($n.Current.Name -ne '') { $names += $n.Current.Name } }
Write-Output "HAS_TOAST=$([bool]($names -match '已记账|成功|150.50'))"
$names | Where-Object { $_ -match '已记账|150.50|成功|失败' } | Select-Object -First 10 | ForEach-Object { Write-Output "MSG=$_" }
Write-Output 'ADD_EXPENSE_DONE'
