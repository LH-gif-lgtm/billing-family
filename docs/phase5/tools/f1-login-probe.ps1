$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName UIAutomationClient
Add-Type -AssemblyName UIAutomationTypes
Add-Type -AssemblyName System.Windows.Forms
Add-Type -AssemblyName System.Drawing
Add-Type @"
using System;
using System.Text;
using System.Runtime.InteropServices;
public static class W32F1 {
  [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out RECT r);
  [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr h);
  [DllImport("user32.dll")] public static extern bool SetCursorPos(int x, int y);
  [DllImport("user32.dll")] public static extern void mouse_event(uint flags, uint dx, uint dy, uint data, UIntPtr extra);
  public const uint LEFTDOWN = 0x0002;
  public const uint LEFTUP = 0x0004;
  [StructLayout(LayoutKind.Sequential)] public struct RECT { public int Left,Top,Right,Bottom; }
}
"@
[void][W32F1]::SetProcessDPIAware()
function B([string]$b) { [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($b)) }
$loginTitle = B '5a625bqt5oiQ5ZGY55m75b2V'
$mainTitle = B '5a625bqt6LSm5pys'
$next = B '5LiL5LiA5q2l'
$loginLabel = B '5a6J5YWo55m75b2V'
$root = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-Final-Quality-Gate\Billing'
$out = 'C:\Users\L.L\Desktop\billing\docs\screenshots\phase5-final-quality'
function Get-AppWindow {
    Get-Process Billing -ErrorAction SilentlyContinue |
        Where-Object { $_.MainWindowHandle -ne 0 -and $_.MainWindowTitle -ne '' } |
        Select-Object -First 1
}
function Wait-AppWindow([string]$titleLike, [int]$seconds = 30) {
    $deadline = (Get-Date).AddSeconds($seconds)
    while ((Get-Date) -lt $deadline) {
        $w = Get-AppWindow
        if ($null -ne $w -and $w.MainWindowTitle -like "*$titleLike*") { return $w }
        Start-Sleep -Milliseconds 400
    }
    throw "window not found: $titleLike"
}
function Root($w) { [System.Windows.Automation.AutomationElement]::FromHandle($w.MainWindowHandle) }
function All($r) { $r.FindAll([System.Windows.Automation.TreeScope]::Descendants, [System.Windows.Automation.Condition]::TrueCondition) }
function Find-Name($r, [string]$name, [string]$type = '') {
    foreach ($n in (All $r)) {
        if ($n.Current.Name -eq $name -and ($type -eq '' -or $n.Current.ControlType.ProgrammaticName -eq $type)) { return $n }
    }
    return $null
}
function Find-Like($r, [string]$text, [string]$type = '') {
    foreach ($n in (All $r)) {
        if ($n.Current.Name -like "*$text*" -and ($type -eq '' -or $n.Current.ControlType.ProgrammaticName -eq $type)) { return $n }
    }
    return $null
}
function Invoke-Element($n) {
    if ($null -eq $n) { throw 'element missing' }
    $n.GetCurrentPattern([System.Windows.Automation.InvokePattern]::Pattern).Invoke()
    Start-Sleep -Milliseconds 900
}
function Click-Element($n) {
    if ($null -eq $n) { throw 'element missing' }
    $b = $n.Current.BoundingRectangle
    $x = [int]($b.X + $b.Width / 2)
    $y = [int]($b.Y + $b.Height / 2)
    [void][W32F1]::SetCursorPos($x, $y)
    Start-Sleep -Milliseconds 200
    [W32F1]::mouse_event([W32F1]::LEFTDOWN, 0, 0, 0, [UIntPtr]::Zero)
    Start-Sleep -Milliseconds 80
    [W32F1]::mouse_event([W32F1]::LEFTUP, 0, 0, 0, [UIntPtr]::Zero)
    Start-Sleep -Milliseconds 1200
}
function Toggle-Element($n) {
    if ($null -eq $n) { throw 'element missing' }
    $n.GetCurrentPattern([System.Windows.Automation.TogglePattern]::Pattern).Toggle()
    Start-Sleep -Milliseconds 600
}
function Set-Text($n, [string]$text) {
    if ($null -eq $n) { throw 'element missing' }
    $n.SetFocus()
    Start-Sleep -Milliseconds 300
    [System.Windows.Forms.SendKeys]::SendWait($text)
    Start-Sleep -Milliseconds 500
}
function Capture-Window($w, [string]$path) {
    $r = New-Object W32F1+RECT
    [void][W32F1]::GetWindowRect($w.MainWindowHandle, [ref]$r)
    $bmp = New-Object System.Drawing.Bitmap ($r.Right - $r.Left), ($r.Bottom - $r.Top)
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.CopyFromScreen($r.Left, $r.Top, 0, 0, $bmp.Size)
    $bmp.Save($path, [System.Drawing.Imaging.ImageFormat]::Png)
    $g.Dispose(); $bmp.Dispose()
    Write-Output "CAPTURE=$path"
}
function Dump-Tree($r, [int]$limit = 220) {
    $all = All $r
    Write-Output "NODES=$($all.Count)"
    $i = 0
    foreach ($n in $all) {
        if ($i -ge $limit) { break }
        $pats = @()
        foreach ($pat in @([System.Windows.Automation.InvokePattern]::Pattern,
                           [System.Windows.Automation.TogglePattern]::Pattern,
                           [System.Windows.Automation.SelectionItemPattern]::Pattern,
                           [System.Windows.Automation.ValuePattern]::Pattern,
                           [System.Windows.Automation.ExpandCollapsePattern]::Pattern,
                           [System.Windows.Automation.SelectionPattern]::Pattern)) {
            try { if ($n.TryGetCurrentPattern($pat, [ref]([object]$null))) { $pats += $pat.ProgrammaticName } } catch { }
        }
        $b = $n.Current.BoundingRectangle
        Write-Output ("[{0}] {1} NAME='{2}' AID='{3}' RECT={4},{5},{6},{7} EN={8} PAT={9}" -f `
            $i, $n.Current.ControlType.ProgrammaticName, ($n.Current.Name -replace "`r?`n", '/'), `
            $n.Current.AutomationId, [int]$b.X, [int]$b.Y, [int]$b.Width, [int]$b.Height, `
            $n.Current.IsEnabled, ($pats -join ','))
        $i++
    }
}

Get-Process Billing -ErrorAction SilentlyContinue | Stop-Process -Force
Start-Sleep -Milliseconds 700
Start-Process -FilePath (Join-Path $root 'Billing.exe') -WorkingDirectory $root | Out-Null
$loginWin = Wait-AppWindow $loginTitle
[void][W32F1]::SetForegroundWindow($loginWin.MainWindowHandle)
Start-Sleep -Milliseconds 800
$lr = Root $loginWin
# 默认选中管理员；点击“下一步”
Click-Element (Find-Name $lr $next 'ControlType.Button')
Start-Sleep -Milliseconds 1500
$lr = Root $loginWin
Capture-Window $loginWin (Join-Path $out 'f1-00-pin-step.png')
Dump-Tree $lr 50
$edit = Find-Like $lr '' 'ControlType.Edit'
if ($null -eq $edit) {
    foreach ($n in (All $lr)) {
        if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Edit') { $edit = $n; break }
    }
}
if ($null -eq $edit) { throw 'PIN edit not found' }
Set-Text $edit '482913'
Invoke-Element (Find-Name $lr $loginLabel 'ControlType.Button')
$main = Wait-AppWindow $mainTitle 40
[void][W32F1]::SetForegroundWindow($main.MainWindowHandle)
Start-Sleep -Seconds 4
$mr = Root $main
Capture-Window $main (Join-Path $out 'f1-01-admin-dashboard.png')
Dump-Tree $mr 260
Write-Output "MAIN_TITLE=$($main.MainWindowTitle)"
Write-Output 'LOGIN_PROBE_DONE'
