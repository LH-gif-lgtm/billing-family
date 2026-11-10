// R8 收尾：按 R4 同一批基线对保护资产、旧系统原件和根 logs 做最终复核。
// 只读：仅计算 SHA-256 与文件数，不打开账本、不启动发行物、不写任何业务目录。
// 运行：node tools/trade/R8AssetAudit.mjs
import { createHash } from "node:crypto";
import { readFile, readdir, stat } from "node:fs/promises";
import { join, resolve } from "node:path";

const repo = resolve(import.meta.dirname, "..", "..");
// 旧系统（XgjSmt/小管家商贸通）原件以「小管家商贸通」目录为根（DATA\、XgjSmt.exe 等）。
const legacyRoot = resolve(repo, "..", "小管家商贸通");
const baseline = JSON.parse(await readFile(join(repo,
    "docs/trade-fusion/p5-modernization/p5-0-r4-closure-r1/evidence/final-asset-audit.json"), "utf8"));

const sha = async path => createHash("sha256").update(await readFile(path)).digest("hex");
const exists = async path => { try { await stat(path); return true; } catch { return false; } };

let assetOk = 0;
const assetRows = [];
for (const asset of baseline.protectedAssets) {
    const path = join(repo, asset.path);
    if (await exists(path)) {
        const digest = await sha(path);
        const same = digest === asset.sha256;
        if (same) assetOk++;
        assetRows.push({ path: asset.path, expected: asset.sha256, actual: digest, same });
    } else {
        assetRows.push({ path: asset.path, expected: asset.sha256, actual: null, same: false, missing: true });
    }
}

let legacyOk = 0, legacyBad = 0, legacyMissing = 0;
const legacyBadRows = [];
for (const item of baseline.legacy) {
    const path = item.path ?? item.file ?? item.relativePath;
    const expected = item.expected ?? item.sha256 ?? item.hash;
    if (!path || !expected) throw new Error("legacy row shape: " + JSON.stringify(Object.keys(item)));
    const full = join(legacyRoot, path);
    if (await exists(full)) {
        const digest = await sha(full);
        if (digest === expected) legacyOk++; else { legacyBad++; legacyBadRows.push({ path, expected, actual: digest }); }
    } else legacyMissing++;
}

const logsDir = join(repo, "logs");
let logsCount = 0;
try {
    for (const entry of await readdir(logsDir)) {
        if ((await stat(join(logsDir, entry))).isFile()) logsCount++;
    }
} catch { /* logs 目录缺失时记录 0 */ }

const result = {
    capturedAtUtc: new Date().toISOString(),
    branch: "feature/trade-fusion-p4-r1-closure",
    baseline: "p5-0-r4-closure-r1/evidence/final-asset-audit.json",
    protectedAssets: { total: baseline.protectedAssets.length, ok: assetOk,
        rows: assetRows.filter(r => !r.same) },
    legacy: { total: baseline.legacy.length, ok: legacyOk, changed: legacyBad, missing: legacyMissing,
        rows: legacyBadRows },
    rootLogs: { count: logsCount, baselineCount: 31 },
    note: "只读复核；未打开账本、未启动发行物。不匹配行明细只在异常时记录。"
};
console.log(JSON.stringify(result, null, 2));
if (assetOk !== baseline.protectedAssets.length || legacyOk !== baseline.legacy.length) process.exitCode = 1;
