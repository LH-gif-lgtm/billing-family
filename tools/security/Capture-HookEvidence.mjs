import { copyFile, mkdir, readFile, writeFile } from "node:fs/promises";
import { createHash } from "node:crypto";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
const repo = resolve(here, "..", "..");
const log = join(repo, "build", "security-hook-replacement.log");
const stamp = new Date().toISOString().replace(/[-:]/g, "").replace(/\..+/, "");
const out = join(repo, "docs", "trade-fusion", "final-delivery", "evidence",
    "security-refactor", "hook-replacement-" + stamp);
await mkdir(out, { recursive: true });
await copyFile(log, join(out, "TEST_LOG.txt"));
const files = [
    "tools/security/BillingSecurityGate.mjs",
    "tools/security/R7SqlCheck.java",
    "tools/security/semgrep/java-security.yml",
    "tools/security/Install-BillingSecurityHook.ps1",
    "tools/security/Uninstall-BillingSecurityHook.ps1",
    "tools/security/Test-BillingSecurityHookReplacement.mjs",
    "tools/security/Test-SecurityAcceptance.ps1"
];
const lines = [];
for (const file of files) {
    const bytes = await readFile(join(repo, file));
    lines.push(createHash("sha256").update(bytes).digest("hex") + " *" + file);
}
await writeFile(join(out, "SHA256SUMS.txt"), lines.join("\n") + "\n");
console.log(out);
