# Preflight for MSI lifecycle testing. Read-only; never installs or elevates.
param([string]$OutputDir = "build\r12-msi-env")
$ErrorActionPreference = "Stop"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
Set-Location $repo
$root = Join-Path $repo $OutputDir
if ($root -notmatch [regex]::Escape((Join-Path $repo "build"))) { throw "OutputDir must stay under build." }
New-Item -ItemType Directory -Force -Path $root | Out-Null
$identity = [Security.Principal.WindowsIdentity]::GetCurrent()
$principal = New-Object Security.Principal.WindowsPrincipal($identity)
$admin = $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
$realLedger = Join-Path $env:LOCALAPPDATA "Billing\data\billing.db"
$programDir = "C:\Program Files\Billing"
$os = Get-CimInstance Win32_OperatingSystem
$computer = Get-CimInstance Win32_ComputerSystem
$uninstallKeys = @()
foreach ($path in @(
        "HKLM:\Software\Microsoft\Windows\CurrentVersion\Uninstall\*",
        "HKLM:\Software\WOW6432Node\Microsoft\Windows\CurrentVersion\Uninstall\*",
        "HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\*")) {
    $uninstallKeys += Get-ItemProperty $path -ErrorAction SilentlyContinue |
        Where-Object { $_.DisplayName -like "Billing*" } |
        Select-Object DisplayName, DisplayVersion, InstallLocation, UninstallString
}
$problems = [System.Collections.Generic.List[string]]::new()
if (-not $admin) { $problems.Add("not elevated; per-machine MSI lifecycle needs an elevated test shell") | Out-Null }
if (Test-Path $realLedger) { $problems.Add("real ledger present at $realLedger; use a clean VM/test user") | Out-Null }
if (Test-Path $programDir) { $problems.Add("existing Program Files\\Billing; uninstall/clean before lifecycle test") | Out-Null }
if ($uninstallKeys.Count -gt 0) { $problems.Add("existing Billing uninstall registration") | Out-Null }
$lines = @(
    "os=$($os.Caption) $($os.Version) build=$($os.BuildNumber)",
    "manufacturer=$($computer.Manufacturer) model=$($computer.Model)",
    "user=$($env:USERDOMAIN)\$($env:USERNAME) elevated=$admin",
    "realLedgerPresent=$([bool](Test-Path $realLedger))",
    "programFilesBillingPresent=$([bool](Test-Path $programDir))",
    "billingUninstallEntries=$($uninstallKeys.Count)",
    "virtualMachineHint=$($computer.Model -match 'Virtual|VMware|VirtualBox|Hyper-V|KVM')",
    "result=$(if ($problems.Count -eq 0) { 'MSI_ENV_READY' } else { 'MSI_ENV_NOT_READY' })"
)
$problems | ForEach-Object { $lines += "problem=$_" }
$lines += "checkedAt=$(Get-Date -Format o)"
$lines | Set-Content -Encoding UTF8 (Join-Path $root "ENVIRONMENT.txt")
$lines | ForEach-Object { Write-Output $_ }
if ($problems.Count -gt 0) { exit 2 }
exit 0
