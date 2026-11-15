import { readFile } from "node:fs/promises";
import dns from "node:dns/promises";
import https from "node:https";
import net from "node:net";

// OSV public dependency check. Sends only Maven coordinates + versions.
// Pins the validated public IP, rejects private/reserved addresses, never follows redirects.
const args = process.argv.slice(2);
function option(name, fallback = null) {
    const index = args.indexOf(name);
    return index >= 0 && index + 1 < args.length ? args[index + 1] : fallback;
}
const file = option("--file");
const fixture = option("--fixture");
const endpointHost = "api.osv.dev";
if (!file) {
    console.error("CVE_SCAN_FAILED missing --file");
    process.exit(1);
}
function isPrivateIPv4(address) {
    const parts = address.split(".").map(Number);
    if (parts.length !== 4 || parts.some(x => !Number.isInteger(x) || x < 0 || x > 255)) return true;
    const [a, b] = parts;
    return a === 0 || a === 10 || a === 127 || a >= 224
        || (a === 100 && b >= 64 && b <= 127)
        || (a === 169 && b === 254)
        || (a === 172 && b >= 16 && b <= 31)
        || (a === 192 && b === 168)
        || (a === 192 && b === 0)
        || (a === 198 && (b === 18 || b === 19))
        || (a === 198 && b === 51 && parts[2] === 100)
        || (a === 203 && b === 0 && parts[2] === 113);
}
function isPrivateAddress(address) {
    const version = net.isIP(address);
    if (version === 4) return isPrivateIPv4(address);
    if (version === 6) {
        const lower = address.toLowerCase();
        if (lower === "::" || lower === "::1") return true;
        if (lower.startsWith("fc") || lower.startsWith("fd")) return true;
        if (/^fe[89ab]/.test(lower)) return true;
        if (lower.startsWith("ff")) return true;
        if (lower.startsWith("2001:db8:")) return true;
        const mapped = /^::ffff:(\d+\.\d+\.\d+\.\d+)$/.exec(lower);
        if (mapped) return isPrivateIPv4(mapped[1]);
    }
    return true;
}
async function resolvePublic(host) {
    const records = await dns.lookup(host, { all: true, verbatim: true });
    if (records.length === 0) throw new Error("no DNS records");
    for (const record of records) {
        if (isPrivateAddress(record.address)) {
            throw new Error("resolved private/reserved address: " + record.address);
        }
    }
    return records[0];
}
function postJson(address, family, body) {
    return new Promise((resolve, reject) => {
        const payload = Buffer.from(JSON.stringify(body), "utf8");
        const request = https.request({
            host: address,
            family,
            port: 443,
            servername: endpointHost,
            path: "/v1/querybatch",
            method: "POST",
            headers: {
                Host: endpointHost,
                "Content-Type": "application/json",
                "Content-Length": payload.length,
                "User-Agent": "billing-osv-check/1.0"
            },
            timeout: 30000,
            rejectUnauthorized: true
        }, response => {
            const chunks = [];
            let bytes = 0;
            response.on("data", chunk => {
                bytes += chunk.length;
                if (bytes > 8 * 1024 * 1024) {
                    request.destroy(new Error("response too large"));
                    return;
                }
                chunks.push(chunk);
            });
            response.on("end", () => {
                if (response.statusCode !== 200) {
                    reject(new Error("OSV HTTP " + response.statusCode));
                    return;
                }
                try {
                    resolve(JSON.parse(Buffer.concat(chunks).toString("utf8")));
                } catch (error) {
                    reject(new Error("OSV invalid JSON"));
                }
            });
        });
        request.on("timeout", () => request.destroy(new Error("OSV timeout")));
        request.on("error", reject);
        request.end(payload);
    });
}
const lines = (await readFile(file, "utf8")).split(/\r?\n/);
const packages = [];
const seen = new Set();
for (const line of lines) {
    const match = /^\s+([A-Za-z0-9_.-]+):([A-Za-z0-9_.-]+):jar(?::([A-Za-z0-9_.-]+))?:([^:\s]+):([A-Za-z0-9_.-]+)/.exec(line);
    if (!match) continue;
    const [, group, artifact, , maybeVersion] = match;
    const version = /^\d/.test(maybeVersion) ? maybeVersion : null;
    if (!version) continue;
    const key = group + ":" + artifact + ":" + version;
    if (seen.has(key)) continue;
    seen.add(key);
    packages.push({ name: group + ":" + artifact, version });
}
if (packages.length === 0) {
    console.error("CVE_SCAN_FAILED no packages parsed");
    process.exit(1);
}
let response;
let endpoint;
try {
    if (fixture) {
        const raw = JSON.parse(await readFile(fixture, "utf8"));
        if (Array.isArray(raw.results)) {
            response = raw;
        } else if (Array.isArray(raw.vulnerabilities)) {
            // Accept a previously produced billing-osv output as a test fixture and
            // convert it back to per-query results. Fixture mode is never used by the
            // production scheduled scan.
            const byPackage = new Map();
            for (const vulnerability of raw.vulnerabilities) {
                const key = vulnerability.package + ":" + vulnerability.version;
                if (!byPackage.has(key)) byPackage.set(key, []);
                byPackage.get(key).push({
                    id: vulnerability.id,
                    aliases: vulnerability.aliases || [],
                    summary: vulnerability.summary || "",
                    severity: vulnerability.severity
                        ? [{ type: "FIXTURE", score: String(vulnerability.severity) }] : [],
                    modified: vulnerability.modified || null
                });
            }
            response = {
                results: packages.map(pkg => {
                    const vulns = byPackage.get(pkg.name + ":" + pkg.version) || [];
                    return vulns.length > 0 ? { vulns } : {};
                })
            };
        } else {
            throw new Error("fixture shape invalid");
        }
        endpoint = "fixture";
    } else {
        const record = await resolvePublic(endpointHost);
        response = await postJson(record.address, record.family,
            { queries: packages.map(pkg => ({ package: { name: pkg.name, ecosystem: "Maven" }, version: pkg.version })) });
        endpoint = "https://" + endpointHost + "/v1/querybatch";
    }
    if (!response || !Array.isArray(response.results)) throw new Error("missing results array");
} catch (error) {
    const output = {
        schema: "billing-osv-dependency-check/v1",
        result: "CVE_SCAN_UNAVAILABLE",
        reason: String(error.message || error).slice(0, 300),
        packages: packages.length,
        endpoint: endpointHost,
        limitations: ["No vulnerability conclusion is valid when the scanner/database is unavailable."]
    };
    console.log(JSON.stringify(output, null, 2));
    process.exit(3);
}
const vulnerabilities = [];
let noKnown = 0;
let unknown = 0;
for (let i = 0; i < packages.length; i++) {
    const pkg = packages[i];
    const result = response.results[i];
    if (!result || typeof result !== "object") {
        unknown++;
        continue;
    }
    if (!Array.isArray(result.vulns) || result.vulns.length === 0) {
        noKnown++;
        continue;
    }
    for (const vuln of result.vulns) {
        const severity = vuln.database_specific?.severity
            || (Array.isArray(vuln.severity) ? vuln.severity.map(s => s.score || s.type).join(",") : "UNKNOWN");
        vulnerabilities.push({
            package: pkg.name,
            version: pkg.version,
            id: vuln.id,
            aliases: Array.isArray(vuln.aliases) ? vuln.aliases : [],
            summary: String(vuln.summary || "").slice(0, 240),
            severity,
            modified: vuln.modified || null
        });
    }
}
const result = vulnerabilities.length > 0 ? "VULNERABILITIES_FOUND"
    : unknown > 0 ? "PARTIAL_UNKNOWN" : "NO_KNOWN_VULNERABILITIES";
const output = {
    schema: "billing-osv-dependency-check/v1",
    result,
    endpoint,
    packages: packages.length,
    queried: response.results.length,
    noKnownVulnerabilities: noKnown,
    unknownPackages: unknown,
    vulnerabilityCount: vulnerabilities.length,
    vulnerabilities,
    usageAssessment: "NOT_DETERMINED",
    reviewRequired: vulnerabilities.length > 0,
    limitations: [
        "OSV is a public vulnerability database; absence of a match is not proof of safety.",
        "Dependency usage/exploitability still requires human assessment.",
        "No automatic upgrade or source upload is performed."
    ]
};
console.log(JSON.stringify(output, null, 2));
process.exit(0);
