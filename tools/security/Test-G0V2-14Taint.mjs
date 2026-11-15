import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { mkdtemp, readFile, rm, writeFile, mkdir, copyFile } from "node:fs/promises";
import { dirname, join, resolve } from "node:path";
import { tmpdir } from "node:os";
import { fileURLToPath } from "node:url";

// G0V2-14 覆盖验证：R7 深度层（全源 proven-constant 语义分析）与 Semgrep OSS
// taint 第二意见层（过程内数据流）在统一用例集上的实际裁决矩阵。
// 断言"动态必拦、常量放行、对抗不可绕"，并输出每个用例的两层裁决供报告引用。
const here = dirname(fileURLToPath(import.meta.url));
const repo = resolve(here, "..", "..");
const fixtures = join(here, "fixtures", "g0v2-14");
const rules = join(here, "semgrep", "java-security.yml");
const sqlCheck = join(here, "R7SqlCheck.java");
const core = join(process.env.USERPROFILE || process.env.HOME || ".",
    ".zcode", "mimosa-runtime", "semgrep-1.136.0", "Lib", "site-packages",
    "semgrep", "bin", "semgrep-core.exe");

const CASES = [
    "PositiveCases",
    "NegativeCases",
    "AdversarialCases",
    "SanitizerCases",
    "CrossFileA",
    "CrossFileB"
];

const EXPECTED_R7_FLAGGED = {
    "PositiveCases.java": 14,
    "NegativeCases.java": 0,
    "AdversarialCases.java": 5,
    "SanitizerCases.java": 1,
    "CrossFileA.java": 1,
    "CrossFileB.java": 0
};
const EXPECTED_SINKS = 40;

function run(command, args, options = {}) {
    const result = spawnSync(command, args, {
        cwd: options.cwd || repo,
        encoding: "utf8",
        maxBuffer: 64 * 1024 * 1024,
        windowsHide: true,
        shell: false,
        timeout: options.timeout || 240000
    });
    if (result.error) throw new Error(command + ": " + result.error.message);
    return result;
}

function semgrep(javaFile) {
    const result = run(core, ["-rules", rules, "-json_nodots", "-lang", "java", javaFile]);
    if (result.status !== 0) {
        throw new Error("semgrep-core exit=" + result.status + " " + String(result.stderr).slice(0, 300));
    }
    const parsed = JSON.parse(result.stdout);
    if (!Array.isArray(parsed.results) || !Array.isArray(parsed.errors) || parsed.errors.length > 0) {
        throw new Error("semgrep-core incomplete result for " + javaFile);
    }
    return parsed.results.map(finding => ({
        rule: finding.check_id,
        line: finding.start?.line ?? 0
    }));
}

const work = await mkdtemp(join(tmpdir(), "billing-g0v2-14-"));
try {
    const src = join(work, "src");
    await mkdir(src, { recursive: true });
    for (const name of CASES) {
        await copyFile(join(fixtures, name + ".java.txt"), join(src, name + ".java"));
    }
    const r7 = run("java", [sqlCheck, src, src]);
    const r7Text = String(r7.stdout || "");
    const complete = /^R7_SQL_COMPLETE (\d+) (\d+) (\d+)$/m.exec(r7Text);
    assert.ok(complete, "R7 summary missing: " + r7Text + String(r7.stderr || ""));
    const [, filesScanned, sinks, flagged] = complete.map(Number);
    assert.equal(filesScanned, CASES.length, "R7 must attribute every fixture file");
    assert.equal(sinks, EXPECTED_SINKS, "sink count changed; review the matrix");
    assert.equal(flagged, 21, "unexpected R7 flagged total:\n" + r7Text);

    const flaggedByFile = {};
    for (const line of r7Text.split(/\r?\n/)) {
        const match = /^REVIEW ([^:]+):(\d+) /.exec(line);
        if (!match) continue;
        const file = match[1].replaceAll("\\", "/").split("/").pop();
        flaggedByFile[file] = (flaggedByFile[file] || 0) + 1;
    }
    for (const [file, expected] of Object.entries(EXPECTED_R7_FLAGGED)) {
        assert.equal(flaggedByFile[file] || 0, expected, "R7 verdict drift for " + file);
    }

    const matrix = [];
    const semgrepByFile = {};
    for (const name of CASES) {
        const file = join(src, name + ".java");
        const findings = semgrep(file);
        const ids = [...new Set(findings.map(finding => finding.rule))].sort();
        semgrepByFile[name] = { ids, findings };
        matrix.push({
            case: name + ".java",
            r7Flagged: flaggedByFile[name + ".java"] || 0,
            semgrepRules: ids
        });
    }
    const taintLines = name => semgrepByFile[name].findings
        .filter(finding => finding.rule === "billing-java-sql-taint-param")
        .map(finding => finding.line);
    for (const row of matrix) {
        console.log("G0V2-14_CASE " + row.case + " r7Flagged=" + row.r7Flagged +
            " semgrep=" + (row.semgrepRules.join(",") || "none"));
    }

    // 第二意见层必须独立贡献"局部变量/复合赋值"类过程内检测。
    assert.ok(semgrepByFile.PositiveCases.ids.includes("billing-java-sql-taint-param"),
        "taint layer must flag at least one positive case");
    assert.ok(semgrepByFile.PositiveCases.ids.includes("billing-java-sql-concat-direct"),
        "direct concat rule must remain active");
    // 反例（常量/数值 sanitizer）不得被 taint 层误报。
    assert.deepEqual(taintLines("NegativeCases"), [],
        "taint layer must not flag constant/sanitized negatives");
    // 边界例：S1（parseInt，第 9 行）净化放行；S2（第 14 行）必须命中。
    assert.ok(!taintLines("SanitizerCases").includes(9),
        "taint layer must honor Integer.parseInt sanitizer");
    assert.ok(taintLines("SanitizerCases").includes(14),
        "taint layer must flag unsanitized LIMIT concatenation");
    // 跨文件用例：R7 必须覆盖；taint 层对"参数进入调用再返回至汇点"同样保守命中。
    assert.equal(flaggedByFile["CrossFileA.java"] || 0, 1, "R7 must cover cross-file flow");
    assert.ok(semgrepByFile.CrossFileA.findings.length >= 1,
        "taint layer is expected to conservatively flag the cross-file call chain");

    console.log("G0V2-14_COVERAGE r7Sinks=" + sinks + " r7Flagged=" + flagged +
        " semgrepTaintLayer=ACTIVE crossFileR7=1 crossFileSemgrep=" +
        semgrepByFile.CrossFileA.findings.length);
    console.log("G0V2-14_TAINT=PASS");
} finally {
    await rm(work, { recursive: true, force: true });
}
