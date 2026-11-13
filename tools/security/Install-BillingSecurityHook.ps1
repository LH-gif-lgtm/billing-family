param(
    [Parameter(Mandatory = $true)][string]$Repo,
    [switch]$Apply,
    [string]$ApproveToken = ""
)
$ErrorActionPreference = "Stop"
$repoPath = (Resolve-Path $Repo).Path
$gitDir = Join-Path $repoPath ".git"
if (-not (Test-Path $gitDir)) { throw "not a Git repository: $repoPath" }
$hook = Join-Path $gitDir "hooks\pre-commit"
if (-not $Apply) {
    "BILLING_SECURITY_HOOK_DRY_RUN repo=$repoPath hook=$hook"
    "action=re-run with -Apply -ApproveToken I_APPROVE_G0_SECURITY_HOOK_REPLACEMENT"
    exit 0
}
if ($ApproveToken -ne "I_APPROVE_G0_SECURITY_HOOK_REPLACEMENT") {
    throw "explicit approval token required; real repository hook not changed"
}
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
$backupRoot = Join-Path $gitDir "billing-security-hook-backup"
$backupDir = Join-Path $backupRoot $stamp
New-Item -ItemType Directory -Force -Path $backupDir | Out-Null
$backupFile = Join-Path $backupDir "pre-commit"
if (Test-Path $hook) {
    Copy-Item -LiteralPath $hook -Destination $backupFile -Force
    $before = (Get-FileHash $hook -Algorithm SHA256).Hash.ToLower()
    "backup=true backupFile=$backupFile sha256=$before"
} else {
    Set-Content -Path (Join-Path $backupDir "ABSENT.txt") -Value "no previous pre-commit hook" -Encoding UTF8
    "backup=absent backupFile=$backupFile"
}
$hookBody = @'
#!/usr/bin/env node
"use strict";
const { spawnSync } = require("node:child_process");
const fs = require("node:fs");
const path = require("node:path");
const rootResult = spawnSync("git", ["rev-parse", "--show-toplevel"], { encoding: "utf8" });
if (rootResult.status !== 0) {
  process.stderr.write("Billing security hook: cannot resolve repository root\n");
  process.exit(1);
}
const root = rootResult.stdout.trim();
if (!process.env.BILLING_SECURITY_CLASSPATH) {
  const classpathFile = path.join(root, "build", "security-classpath.txt");
  try {
    const classpath = fs.readFileSync(classpathFile, "utf8").trim();
    if (!classpath) throw new Error("empty classpath");
    process.env.BILLING_SECURITY_CLASSPATH = classpath;
  } catch {
    process.stderr.write("Billing security hook: missing build/security-classpath.txt; run tools/security/Prepare-SecurityGate.ps1" + String.fromCharCode(10));
    process.exit(1);
  }
}
const gate = path.join(root, "tools", "security", "BillingSecurityGate.mjs");
const args = [gate, "--repo", root];
if (process.env.BILLING_SECURITY_CORE) args.push("--core", process.env.BILLING_SECURITY_CORE);
if (process.env.BILLING_SECURITY_SQLCHECK) args.push("--sqlcheck", process.env.BILLING_SECURITY_SQLCHECK);
if (process.env.BILLING_SECURITY_RULES) args.push("--rules", process.env.BILLING_SECURITY_RULES);
const result = spawnSync(process.execPath, args, { stdio: "inherit", env: process.env });
process.exit(result.status === null ? 1 : result.status);
'@
New-Item -ItemType Directory -Force -Path (Split-Path $hook -Parent) | Out-Null
[IO.File]::WriteAllText($hook, $hookBody, (New-Object Text.UTF8Encoding($false)))
$after = (Get-FileHash $hook -Algorithm SHA256).Hash.ToLower()
$receipt = @(
    "repo=$repoPath",
    "hook=$hook",
    "backupDir=$backupDir",
    "backupFile=$backupFile",
    "installedSha256=$after",
    "installedAt=$(Get-Date -Format o)",
    "rollback=powershell -NoProfile -ExecutionPolicy Bypass -File tools/security/Uninstall-BillingSecurityHook.ps1 -Repo `"$repoPath`" -BackupDir `"$backupDir`""
)
$receiptPath = Join-Path $backupDir "INSTALL_RECEIPT.txt"
$receipt | Set-Content -Encoding UTF8 $receiptPath
$receipt | ForEach-Object { Write-Output $_ }
"receipt=$receiptPath"
exit 0
