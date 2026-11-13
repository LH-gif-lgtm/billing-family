import { copyFile, mkdir, readFile, writeFile } from "node:fs/promises";
import { createHash } from "node:crypto";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
const repo = resolve(here, "..", "..");
const out = join(repo, "docs", "trade-fusion", "final-delivery", "evidence",
    "security-refactor", "hook-install-20261113-213812");
await mkdir(out, { recursive: true });
const logs = [
    ["build/security-hook-reinstall-classpath.log", "REINSTALL_LOG.txt"],
    ["build/security-hook-post-reinstall.log", "POST_REINSTALL_CONTROLS.txt"],
    ["build/d11-service-commit2.log", "D11_SERVICE_COMMIT.txt"]
];
for (const [source, target] of logs) {
    await copyFile(join(repo, source), join(out, target));
}
const receipt = join(repo, ".git", "billing-security-hook-backup", "20261113-213812", "INSTALL_RECEIPT.txt");
try {
    await copyFile(receipt, join(out, "INSTALL_RECEIPT.txt"));
} catch {
    await writeFile(join(out, "INSTALL_RECEIPT.txt"), "receipt unavailable\n");
}
const files = [
    ".git/billing-security-hook-backup/20261113-212251/pre-commit",
    ".git/billing-security-hook-backup/20261113-213812/pre-commit",
    ".git/hooks/pre-commit",
    "tools/security/Install-BillingSecurityHook.ps1",
    "tools/security/Uninstall-BillingSecurityHook.ps1",
    "tools/security/Prepare-SecurityGate.ps1",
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
    "Rollback to the original Mimosa hook:",
    'powershell -NoProfile -ExecutionPolicy Bypass -File tools/security/Uninstall-BillingSecurityHook.ps1 -Repo "' + repo + '" -BackupDir "' + join(repo, ".git", "billing-security-hook-backup", "20261113-212251") + '"',
    "Expected restored SHA-256: 373de4fe47d1011889b3b282c2fdb27901bb7692f7e976d49d178594c4693f2a",
    "Intermediate classpath-aware rollback target: .git/billing-security-hook-backup/20261113-213812/pre-commit (9c0e1771...)"
].join("\n") + "\n");
console.log(out);
