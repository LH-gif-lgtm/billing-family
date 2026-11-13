import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { mkdtemp, rm, writeFile } from "node:fs/promises";
import { dirname, join, resolve } from "node:path";
import { tmpdir } from "node:os";
import { fileURLToPath } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
const script = join(here, "OsvDependencyCheck.mjs");
const root = await mkdtemp(join(tmpdir(), "billing-osv-controls-"));
function run(file, fixture) {
    return spawnSync(process.execPath, [script, "--file", file, "--fixture", fixture],
        { encoding: "utf8", maxBuffer: 8 * 1024 * 1024 });
}
try {
    const deps = join(root, "deps.txt");
    await writeFile(deps, [
        "   example:one:jar:1.0.0:compile",
        "   example:two:jar:2.0.0:compile"
    ].join("\n"));
    const found = join(root, "found.json");
    await writeFile(found, JSON.stringify({ results: [
        { vulns: [{ id: "OSV-TEST-1", summary: "test vulnerability", aliases: ["CVE-TEST-1"],
            database_specific: { severity: "HIGH" } }] },
        {}
    ] }));
    const foundResult = run(deps, found);
    assert.equal(foundResult.status, 0, foundResult.stderr || foundResult.stdout);
    const foundJson = JSON.parse(foundResult.stdout);
    assert.equal(foundJson.result, "VULNERABILITIES_FOUND");
    assert.equal(foundJson.vulnerabilityCount, 1);
    assert.equal(foundJson.noKnownVulnerabilities, 1);
    assert.equal(foundJson.usageAssessment, "NOT_DETERMINED");
    assert.equal(foundJson.reviewRequired, true);

    const clean = join(root, "clean.json");
    await writeFile(clean, JSON.stringify({ results: [{}, {}] }));
    const cleanResult = run(deps, clean);
    assert.equal(cleanResult.status, 0);
    assert.equal(JSON.parse(cleanResult.stdout).result, "NO_KNOWN_VULNERABILITIES");

    const bad = join(root, "bad.json");
    await writeFile(bad, JSON.stringify({ nope: true }));
    const badResult = run(deps, bad);
    assert.equal(badResult.status, 3);
    assert.equal(JSON.parse(badResult.stdout).result, "CVE_SCAN_UNAVAILABLE");

    console.log("OSV_DEPENDENCY_CONTROLS_VERIFIED");
} finally {
    await rm(root, { recursive: true, force: true });
}
