import { copyFile, mkdir, readFile, writeFile } from "node:fs/promises";
import { createHash } from "node:crypto";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
const repo = resolve(here, "..", "..");
const out = join(repo, "docs", "trade-fusion", "final-delivery", "evidence",
    "security-refactor", "hook-install-20261113-212251");
await mkdir(out, { recursive: true });
const logs = [
    ["build/security-hook-install.log", "INSTALL_LOG.txt"],
    ["build/security-hook-real-smoke.log", "REAL_SMOKE.txt"],
    ["build/security-hook-first-real-commit.log", "FIRST_REAL_COMMIT.txt"],
    ["build/security-hook-post-install.log", "POST_INSTALL_CONTROLS.txt"]
];
for (const [source, target] of logs) {
    await copyFile(join(repo, source), join(out, target));
}
const receipt = join(repo, ".git", "billing-security-hook-backup", "20261113-212251", "INSTALL_RECEIPT.txt");
try {
    await copyFile(receipt, join(out, "INSTALL_RECEIPT.txt"));
} catch {
    await writeFile(join(out, "INSTALL_RECEIPT.txt"), "receipt unavailable\n");
}
const files = [
    "build/security-hook-backup/pre-commit.mimosa-373de4fe",
    ".git/hooks/pre-commit",
    ".git/billing-security-hook-backup/20261113-212251/pre-commit",
    "tools/security/Install-BillingSecurityHook.ps1",
    "tools/security/Uninstall-BillingSecurityHook.ps1",
    "tools/security/BillingSecurityGate.mjs",
    "tools/security/R7SqlCheck.java",
    "tools/security/semgrep/java-security.yml"
];
const sums = [];
for (const file of files) {
    const bytes = await readFile(join(repo, file));
    sums.push(createHash("sha256").update(bytes).digest("hex") + " *" + file);
}
await writeFile(join(out, "SHA256SUMS.txt"), sums.join("\n") + "\n");
await writeFile(join(out, "ROLLBACK.txt"), [
    "Rollback command:",
    'powershell -NoProfile -ExecutionPolicy Bypass -File tools/security/Uninstall-BillingSecurityHook.ps1 -Repo "' + repo + '" -BackupDir "' + join(repo, ".git", "billing-security-hook-backup", "20261113-212251") + '"',
    "Expected restored SHA-256: 373de4fe47d1011889b3b282c2fdb27901bb7692f7e976d49d178594c4693f2a",
    "Current installed SHA-256: 9c0e1771ea0b6c5d7c6d604e4a0dc43723b6a9afc28edbe44b7a77a61e1f334d"
].join("\n") + "\n");
console.log(out);
