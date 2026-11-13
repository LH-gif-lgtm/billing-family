import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { mkdtemp, rm, writeFile } from "node:fs/promises";
import { dirname, join, resolve } from "node:path";
import { tmpdir } from "node:os";
import { fileURLToPath } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
const script = join(here, "DependencyInventory.mjs");
const policy = join(here, "dependency-policy.json");
const root = await mkdtemp(join(tmpdir(), "billing-dependency-controls-"));
function run(file) {
    return spawnSync(process.execPath, [script, "--file", file, "--policy", policy],
        { encoding: "utf8", maxBuffer: 8 * 1024 * 1024 });
}
try {
    const safe = join(root, "safe.txt");
    await writeFile(safe, [
        "The following files have been resolved:",
        "   ch.qos.logback:logback-core:jar:1.5.34:compile",
        "   ch.qos.logback:logback-classic:jar:1.5.34:compile",
        "   example:unknown-lib:jar:1.0.0:compile"
    ].join("\n"));
    const safeResult = run(safe);
    assert.equal(safeResult.status, 0, safeResult.stderr || safeResult.stdout);
    const safeJson = JSON.parse(safeResult.stdout);
    assert.equal(safeJson.result, "PASS");
    assert.equal(safeJson.unknownPackages, 1);

    const bad = join(root, "bad.txt");
    await writeFile(bad, "   ch.qos.logback:logback-core:jar:1.5.12:compile\n");
    const badResult = run(bad);
    assert.equal(badResult.status, 2, badResult.stderr || badResult.stdout);
    assert.match(badResult.stdout, /below policy minimum 1\.5\.13/);

    const snapshot = join(root, "snapshot.txt");
    await writeFile(snapshot, "   example:lib:jar:1.0.0-SNAPSHOT:compile\n");
    const snapshotResult = run(snapshot);
    assert.equal(snapshotResult.status, 2);
    assert.match(snapshotResult.stdout, /snapshot runtime dependency/);

    const empty = join(root, "empty.txt");
    await writeFile(empty, "no packages\n");
    const emptyResult = run(empty);
    assert.equal(emptyResult.status, 1);

    console.log("DEPENDENCY_INVENTORY_CONTROLS_VERIFIED");
} finally {
    await rm(root, { recursive: true, force: true });
}
