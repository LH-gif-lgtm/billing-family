import { readFileSync, writeFileSync } from "node:fs";

// G0V2-13 CVE exception gate (fail-closed, offline, deterministic).
// Reads the OSV result JSON plus an explicit exception registry. Every vulnerability
// must match an APPROVED, unexpired, exact package+version entry; otherwise the
// scan remains blocking. Unexpiring registry entries fail as stale so suppressions
// cannot silently outlive the vulnerability they were granted for.
// Exit codes: 0 no blocking vulnerabilities; 2 unexcepted/pending/expired; 1 tool/schema failure.

const args = process.argv.slice(2);
function option(name, fallback = null) {
    const index = args.indexOf(name);
    return index >= 0 && index + 1 < args.length ? args[index + 1] : fallback;
}
const osvPath = option("--osv");
const registryPath = option("--registry", "tools/security/cve-exceptions.json");
const jsonOut = option("--json-out", "");

function fail(message, code = 1) {
    console.error("CVE_EXCEPTION_FAILED " + String(message).replace(/[\r\n]/g, " ").slice(0, 300));
    process.exit(code);
}
function readJson(path, label) {
    try {
        return JSON.parse(readFileSync(path, "utf8").replace(/^\uFEFF/, ""));
    } catch (error) {
        fail(label + " unreadable: " + error.message);
    }
}

const osv = readJson(osvPath, "OSV result");
if (typeof osv !== "object" || osv === null || typeof osv.result !== "string") {
    fail("OSV result schema invalid");
}
const registry = readJson(registryPath, "CVE exception registry");
if (registry.schema !== "billing-cve-exceptions/v1" || !Array.isArray(registry.entries)) {
    fail("CVE exception registry schema invalid");
}
const today = new Date().toISOString().slice(0, 10);
const ids = new Set();
for (const entry of registry.entries) {
    if (!entry || typeof entry.id !== "string" || !/^[A-Za-z0-9._-]{4,80}$/.test(entry.id)) {
        fail("invalid CVE exception id");
    }
    if (ids.has(entry.id)) fail("duplicate CVE exception id: " + entry.id);
    ids.add(entry.id);
    if (typeof entry.package !== "string" || !/^[A-Za-z0-9_.-]+:[A-Za-z0-9_.-]+$/.test(entry.package)) {
        fail("invalid CVE exception package: " + entry.id);
    }
    if (typeof entry.version !== "string" || entry.version.length === 0) {
        fail("invalid CVE exception version: " + entry.id);
    }
    if (!["APPROVED", "PENDING_USER_DECISION"].includes(entry.approval)) {
        fail("invalid CVE exception approval: " + entry.id);
    }
    if (!/^\d{4}-\d{2}-\d{2}$/.test(entry.expiresAt || "")) {
        fail("invalid CVE exception expiry: " + entry.id);
    }
    if (entry.approval === "APPROVED" && (!entry.approvedBy || !entry.approvedAt)) {
        fail("approved CVE exception lacks approver: " + entry.id);
    }
    if (typeof entry.rationale !== "string" || entry.rationale.trim().length < 10) {
        fail("approved CVE exception lacks rationale: " + entry.id);
    }
}
if (osv.result !== "VULNERABILITIES_FOUND") {
    // Clean/unavailable scans do not activate exceptions, but idle/expired entries
    // are surfaced so they cannot silently rot in the registry.
    const idle = registry.entries.map(entry => ({
        id: entry.id,
        package: entry.package + ":" + entry.version,
        approval: entry.approval,
        expired: entry.expiresAt < today
    }));
    if (jsonOut) writeFileSync(jsonOut, JSON.stringify({
        schema: "billing-cve-exceptions/v1",
        result: "NOT_APPLICABLE",
        osvResult: osv.result,
        idleExceptions: idle
    }, null, 2) + "\n");
    console.log("CVE_EXCEPTIONS_NOT_APPLICABLE result=" + osv.result +
        " idle=" + idle.length);
    for (const entry of idle) {
        console.log("CVE_EXCEPTION_IDLE " + entry.id + " " + entry.package +
            " approval=" + entry.approval + " expired=" + entry.expired);
    }
    process.exit(0);
}
if (!Array.isArray(osv.vulnerabilities) || osv.vulnerabilities.length === 0) {
    fail("VULNERABILITIES_FOUND without vulnerability records");
}

const matched = new Set();
const blocking = [];
const applied = [];
for (const vulnerability of osv.vulnerabilities) {
    const aliases = Array.isArray(vulnerability.aliases) ? vulnerability.aliases : [];
    const candidates = [vulnerability.id, ...aliases].filter(Boolean);
    const entry = registry.entries.find(candidate =>
        candidate.package === vulnerability.package
        && candidate.version === vulnerability.version
        && candidates.some(id => String(id).toUpperCase() === candidate.id.toUpperCase()));
    let reason = "";
    if (!entry) {
        reason = "NO_EXCEPTION";
    } else {
        matched.add(entry.id);
        if (entry.approval !== "APPROVED") reason = "EXCEPTION_PENDING_APPROVAL";
        else if (entry.expiresAt < today) reason = "EXCEPTION_EXPIRED";
    }
    if (reason) {
        blocking.push({
            id: vulnerability.id,
            package: vulnerability.package,
            version: vulnerability.version,
            severity: vulnerability.severity || "UNKNOWN",
            reason,
            exceptionId: entry ? entry.id : null
        });
    } else {
        applied.push({
            id: vulnerability.id,
            package: vulnerability.package,
            version: vulnerability.version,
            exceptionId: entry.id
        });
    }
}
const stale = registry.entries.filter(entry => !matched.has(entry.id)).map(entry => entry.id);
const summary = {
    schema: "billing-cve-exceptions/v1",
    result: blocking.length > 0 ? "BLOCK" : (stale.length > 0 ? "STALE_EXCEPTIONS" : "ALL_EXCEPTED"),
    vulnerabilities: osv.vulnerabilities.length,
    blocking,
    exceptionsApplied: applied,
    staleExceptions: stale
};
if (jsonOut) writeFileSync(jsonOut, JSON.stringify(summary, null, 2) + "\n");
for (const item of blocking) {
    console.error("CVE_BLOCKED " + item.id + " " + item.package + ":" + item.version +
        " severity=" + item.severity + " reason=" + item.reason +
        (item.exceptionId ? " exception=" + item.exceptionId : ""));
}
for (const item of applied) {
    console.log("CVE_EXCEPTED " + item.id + " " + item.package + ":" + item.version +
        " exception=" + item.exceptionId);
}
if (stale.length > 0) console.error("CVE_STALE_EXCEPTIONS " + stale.join(","));
if (blocking.length > 0) {
    console.error("CVE_EXCEPTION_GATE=BLOCK blocking=" + blocking.length +
        " excepted=" + applied.length + " stale=" + stale.length);
    process.exit(2);
}
if (stale.length > 0) {
    console.error("CVE_EXCEPTION_GATE=STALE_EXCEPTIONS count=" + stale.length);
    process.exit(1);
}
console.log("CVE_EXCEPTION_GATE=ALL_EXCEPTED excepted=" + applied.length);
process.exit(0);
