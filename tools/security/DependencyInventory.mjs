import { readFile } from "node:fs/promises";

// Dependency inventory/policy check. It is NOT a CVE database and never claims
// "no vulnerabilities"; it enforces a small explicit policy and records unknown
// packages for OSV/OWASP review.
const args = process.argv.slice(2);
function option(name, fallback = null) {
    const index = args.indexOf(name);
    return index >= 0 && index + 1 < args.length ? args[index + 1] : fallback;
}
const file = option("--file");
const policyFile = option("--policy", "tools/security/dependency-policy.json");
if (!file) {
    console.error("DEPENDENCY_CHECK_FAILED missing --file");
    process.exit(1);
}
const policy = JSON.parse(await readFile(policyFile, "utf8"));
const lines = (await readFile(file, "utf8")).split(/\r?\n/);
const packages = [];
for (const line of lines) {
    const match = /^\s+([A-Za-z0-9_.-]+):([A-Za-z0-9_.-]+):jar(?::([A-Za-z0-9_.-]+))?:([^:\s]+):([A-Za-z0-9_.-]+)/.exec(line);
    if (!match) continue;
    const [, group, artifact, classifier, maybeVersion, scope] = match;
    const version = /^\d/.test(maybeVersion) ? maybeVersion : "unknown";
    packages.push({ group, artifact, classifier: classifier || "", version, scope });
}
if (packages.length === 0) {
    console.error("DEPENDENCY_CHECK_FAILED no packages parsed");
    process.exit(1);
}
function numericParts(version) {
    return String(version).split(/[.+-]/).map(part => /^\d+$/.test(part) ? Number(part) : part);
}
function compareVersions(left, right) {
    const a = numericParts(left), b = numericParts(right);
    for (let i = 0; i < Math.max(a.length, b.length); i++) {
        const x = a[i] ?? 0, y = b[i] ?? 0;
        if (typeof x === "number" && typeof y === "number") {
            if (x !== y) return x - y;
        } else {
            const sx = String(x), sy = String(y);
            if (sx !== sy) return sx < sy ? -1 : 1;
        }
    }
    return 0;
}
const blocked = [];
let unknown = 0;
for (const pkg of packages) {
    const key = pkg.group + ":" + pkg.artifact;
    if (pkg.version === "unknown") {
        unknown++;
        continue;
    }
    if (policy.rejectSnapshots && /snapshot/i.test(pkg.version)) {
        blocked.push({ package: key, version: pkg.version, reason: "snapshot runtime dependency" });
        continue;
    }
    const minimum = policy.minimumVersions?.[key];
    if (minimum && compareVersions(pkg.version, minimum) < 0) {
        blocked.push({ package: key, version: pkg.version, reason: "below policy minimum " + minimum });
        continue;
    }
    if (!minimum) unknown++;
}
const result = {
    schema: "billing-dependency-inventory/v1",
    result: blocked.length === 0 ? "PASS" : "BLOCK",
    packages: packages.length,
    unknownPackages: unknown,
    policyChecks: Object.keys(policy.minimumVersions || {}).length,
    blocked,
    coverage: "explicit policy only; NOT a full CVE scan",
    limitations: [
        "No vulnerability database lookup in this offline gate.",
        "Unknown packages are counted, not certified safe.",
        "Run OWASP Dependency-Check/OSV in a networked release job for CVE coverage."
    ]
};
console.log(JSON.stringify(result, null, 2));
if (blocked.length > 0) process.exit(2);
