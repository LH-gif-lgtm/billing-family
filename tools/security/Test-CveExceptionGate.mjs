import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { mkdtemp, rm, writeFile } from "node:fs/promises";
import { dirname, join, resolve } from "node:path";
import { tmpdir } from "node:os";
import { fileURLToPath } from "node:url";

// G0V2-13 exception-gate control tests (offline, synthetic fixtures only).
const here = dirname(fileURLToPath(import.meta.url));
const repo = resolve(here, "..", "..");
const gate = join(here, "CveExceptionGate.mjs");
const root = await mkdtemp(join(tmpdir(), "billing-cve-exceptions-"));

function vuln(id, extra = {}) {
    return {
        schema: "billing-osv-dependency-check/v1",
        result: "VULNERABILITIES_FOUND",
        packages: 1, queried: 1, noKnownVulnerabilities: 0, unknownPackages: 0,
        vulnerabilityCount: 1,
        vulnerabilities: [{
            package: "org.example:demo", version: "1.0.0", id,
            aliases: extra.aliases || [], summary: "synthetic fixture", severity: "HIGH",
            modified: "2026-01-01T00:00:00Z"
        }]
    };
}
function registry(entries) {
    return { schema: "billing-cve-exceptions/v1", entries };
}
function entry(overrides = {}) {
    return {
        id: "CVE-2026-0001",
        package: "org.example:demo",
        version: "1.0.0",
        approval: "APPROVED",
        approvedBy: "fixture",
        approvedAt: "2026-11-15",
        expiresAt: "2027-01-01",
        rationale: "fixture: not exploitable in this configuration",
        ...overrides
    };
}
async function run(osv, reg) {
    const osvPath = join(root, "osv.json");
    const regPath = join(root, "registry.json");
    await writeFile(osvPath, typeof osv === "string" ? osv : JSON.stringify(osv));
    await writeFile(regPath, typeof reg === "string" ? reg : JSON.stringify(reg));
    return spawnSync(process.execPath, [gate, "--osv", osvPath, "--registry", regPath],
        { cwd: repo, encoding: "utf8", timeout: 120000, windowsHide: true });
}
function expect(result, status, pattern, label) {
    assert.equal(result.status, status, label + ": " + result.stdout + result.stderr);
    assert.match(result.stdout + result.stderr, pattern, label + " reason");
    console.log(label + ": exit=" + result.status + " OK");
}

try {
    expect(await run({ schema: "billing-osv-dependency-check/v1", result: "NO_KNOWN_VULNERABILITIES" },
        registry([])), 0, /NOT_APPLICABLE/, "clean scan");
    expect(await run(vuln("CVE-2026-0001"), registry([])), 2, /NO_EXCEPTION/, "no exception");
    expect(await run(vuln("CVE-2026-0001"), registry([entry()])), 0, /ALL_EXCEPTED/, "approved exception");
    expect(await run(vuln("CVE-2026-0001"), registry([entry({ approval: "PENDING_USER_DECISION" })])),
        2, /EXCEPTION_PENDING_APPROVAL/, "pending exception");
    expect(await run(vuln("CVE-2026-0001"), registry([entry({ expiresAt: "2020-01-01" })])),
        2, /EXCEPTION_EXPIRED/, "expired exception");
    expect(await run(vuln("CVE-2026-0001", { aliases: ["GHSA-aaaa-bbbb-cccc"] }),
        registry([entry({ id: "GHSA-aaaa-bbbb-cccc" })])), 0, /ALL_EXCEPTED/, "alias exception");
    expect(await run(vuln("CVE-2026-0001"), registry([entry({ version: "9.9.9" })])),
        2, /NO_EXCEPTION|STALE/, "version mismatch");
    expect(await run(vuln("CVE-2026-0001"),
        registry([entry({ id: "CVE-2026-9999" })])), 2, /STALE_EXCEPTIONS/, "stale exception");
    expect(await run(vuln("CVE-2026-0001"), "{not-json"), 1, /unreadable/, "malformed registry");
    expect(await run({ schema: "billing-osv-dependency-check/v1", result: "NO_KNOWN_VULNERABILITIES" },
        registry([entry()])), 0, /CVE_EXCEPTION_IDLE/, "idle exception surfaced");
    console.log("CVE_EXCEPTION_GATE_CONTROLS=PASS");
} finally {
    await rm(root, { recursive: true, force: true });
}
