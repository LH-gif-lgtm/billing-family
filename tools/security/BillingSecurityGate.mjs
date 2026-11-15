import { spawnSync } from "node:child_process";
import { mkdtemp, mkdir, readFile, rm, stat, writeFile } from "node:fs/promises";
import { createHash } from "node:crypto";
import { dirname, isAbsolute, join, resolve } from "node:path";
import { tmpdir } from "node:os";

// Billing Security Gate: independent of Mimosa. Static checks only.
// It does NOT install or replace any Git hook; the test harness uses it in a temp repo.
// Exit codes: 0 pass; 2 blocking finding; 1 tool/coverage failure (fail closed).

const args = process.argv.slice(2);
function option(name, fallback = null) {
    const index = args.indexOf(name);
    return index >= 0 && index + 1 < args.length ? args[index + 1] : fallback;
}
const repo = resolve(option("--repo", process.cwd()));
const core = resolve(option("--core",
    join(process.env.USERPROFILE || process.env.HOME || ".", ".zcode", "mimosa-runtime",
        "semgrep-1.136.0", "Lib", "site-packages", "semgrep", "bin", "semgrep-core.exe")));
const rules = resolve(option("--rules", join(repo, "tools", "security", "semgrep", "java-security.yml")));
const sqlCheck = resolve(option("--sqlcheck", join(repo, "tools", "security", "R7SqlCheck.java")));
const exceptionsPath = resolve(option("--exceptions",
    join(repo, "tools", "security", "r7-exceptions.json")));
const jsonOut = option("--json-out", "");
const maxBuffer = 64 * 1024 * 1024;

function fail(message, code = 1) {
    console.error("BSG_DENIED " + String(message).replace(/[\r\n]/g, " ").slice(0, 400));
    process.exit(code);
}
function run(command, commandArgs, options = {}) {
    const result = spawnSync(command, commandArgs, {
        cwd: options.cwd || repo,
        encoding: options.encoding || "utf8",
        input: options.input,
        maxBuffer: options.maxBuffer || maxBuffer,
        windowsHide: true,
        shell: false,
        env: options.env || process.env,
        timeout: options.timeout || 120000
    });
    if (result.error) throw new Error(options.label + ": " + result.error.message);
    const allowed = options.allowStatus || [];
    if (result.status !== 0 && !allowed.includes(result.status)) {
        throw new Error(options.label + ": exit=" + result.status + " " +
            String(result.stderr || result.stdout || "").replace(/[\r\n]/g, " ").slice(0, 300));
    }
    return result;
}
function safePath(path) {
    if (!path || path.length > 1024 || path.includes("\\") || path.includes("\0")) return false;
    if (isAbsolute(path) || /^[A-Za-z]:/.test(path)) return false;
    if ([...path].some(ch => ch.charCodeAt(0) < 32) || /[<>:"|?*]/.test(path)) return false;
    const parts = path.split("/");
    if (parts.some(part => !part || part === "." || part === ".." || part.endsWith(".")
        || /^(con|nul|prn|aux|com[1-9]|lpt[1-9])(?:\.|$)/i.test(part))) return false;
    return true;
}
function sha256(text) {
    return createHash("sha256").update(text, "utf8").digest("hex");
}

/*
 * R7 exception registry (scope-declared, hash-bound, approval-gated).
 * An entry may only downgrade an R7 REVIEW at the exact staged line whose trimmed
 * text hash matches. Semgrep findings are never excepted. Entries require an
 * explicit APPROVED status plus approver/date, have an expiry, and any entry that
 * matches no current REVIEW fails the gate as stale — suppressions cannot linger
 * or drift with the code.
 */
async function loadExceptions() {
    let raw;
    try {
        raw = await readFile(exceptionsPath, "utf8");
    } catch (error) {
        if (error.code === "ENOENT") return { entries: [] };
        throw error;
    }
    let parsed;
    try {
        parsed = JSON.parse(raw);
    } catch {
        fail("R7 exception registry is malformed JSON");
    }
    if (parsed?.schema !== "billing-r7-exceptions/v1" || !Array.isArray(parsed.entries)) {
        fail("R7 exception registry schema invalid");
    }
    const seen = new Set();
    for (const entry of parsed.entries) {
        if (!entry || typeof entry.id !== "string" || !/^R7-EXC-[0-9]{3}$/.test(entry.id)) {
            fail("invalid R7 exception id");
        }
        if (seen.has(entry.id)) fail("duplicate R7 exception id: " + entry.id);
        seen.add(entry.id);
        if (!safePath(entry.file) || !entry.file.endsWith(".java")) {
            fail("invalid R7 exception file: " + entry.id);
        }
        if (!Number.isInteger(entry.line) || entry.line < 1) fail("invalid R7 exception line: " + entry.id);
        if (!/^[0-9a-f]{64}$/.test(entry.statementSha256 || "")) {
            fail("invalid R7 exception statement hash: " + entry.id);
        }
        if (!["APPROVED", "PENDING_USER_DECISION"].includes(entry.approval)) {
            fail("invalid R7 exception approval: " + entry.id);
        }
        if (!/^\d{4}-\d{2}-\d{2}$/.test(entry.expiresAt || "")) {
            fail("invalid R7 exception expiry: " + entry.id);
        }
        if (entry.approval === "APPROVED" && (!entry.approvedBy || !entry.approvedAt)) {
            fail("approved R7 exception lacks approver: " + entry.id);
        }
    }
    return parsed;
}

async function main() {
    if (!(await stat(core)).isFile()) fail("semgrep-core unavailable");
    if (!(await stat(rules)).isFile()) fail("local Semgrep rules unavailable");
    if (!(await stat(sqlCheck)).isFile()) fail("SQL checker unavailable");
    const scratch = await mkdtemp(join(tmpdir(), "billing-security-gate-"));
    try {
        const tree = run("git", ["write-tree"], { label: "git write-tree" }).stdout.trim();
        if (!/^[0-9a-f]{40,64}$/.test(tree)) fail("invalid index tree");
        const staged = run("git", ["diff", "--cached", "--name-only", "--diff-filter=ACMRT", "-z"],
            { label: "git staged list" }).stdout.split("\0").filter(Boolean);
        for (const path of staged) {
            if (!safePath(path)) fail("unsafe staged path: " + path);
        }
        const modes = run("git", ["ls-files", "-s", "-z"], { label: "git index modes" }).stdout
            .split("\0").filter(Boolean);
        const java = [];
        const nonJava = [];
        const NON_JAVA_EXTS = [".ps1", ".fxml", ".sql", ".yml", ".yaml", ".json", ".cmd", ".bat"];
        for (const row of modes) {
            const match = /^(\d+) ([0-9a-f]+) (\d+)\t([\s\S]+)$/.exec(row);
            if (!match) continue;
            const [, mode, oid, , path] = match;
            if (!staged.includes(path)) continue;
            if (mode === "120000") fail("staged symbolic link: " + path);
            if (mode === "160000") fail("staged submodule: " + path);
            if (!/^100(644|755)$/.test(mode)) fail("non-regular staged file: " + path);
            const lower = path.toLowerCase();
            if (lower.endsWith(".java")) {
                if (!safePath(path)) fail("unsafe Java path: " + path);
                java.push({ path, oid });
            } else if (NON_JAVA_EXTS.some(ext => lower.endsWith(ext))) {
                if (!safePath(path)) fail("unsafe staged path: " + path);
                nonJava.push({ path, oid, lower });
            }
        }
        if (new Set(java.map(file => file.path.toLowerCase())).size !== java.length) {
            fail("ambiguous staged Java path");
        }
        const javaText = new Map();
        for (const file of java) {
            const blob = run("git", ["cat-file", "blob", file.oid], { label: "git cat-file" }).stdout;
            javaText.set(file.path, blob);
            const destination = join(scratch, file.path);
            await mkdir(dirname(destination), { recursive: true });
            await writeFile(destination, blob, { flag: "wx" });
        }

        // G0V2-19: staged non-Java static checks (PowerShell / FXML / SQL / config).
        // Zero-false-positive survey over the whole repository preceded enabling.
        const nonJavaBlocking = [];
        const NON_JAVA_RULES = [
            { id: "ps-invoke-expression", files: [".ps1"], regex: /Invoke-Expression\s*[\(\$]/ },
            { id: "ps-iex", files: [".ps1"], regex: /\biex\s*[\(\$]/ },
            { id: "ps-encoded-command", files: [".ps1", ".cmd", ".bat"], regex: /-EncodedCommand\b/ },
            { id: "ps-download-exec", files: [".ps1"], regex: /\.(DownloadString|DownloadFile)\s*\(/ },
            { id: "fxml-script-tag", files: [".fxml"], regex: /<script[\s>]/i },
            { id: "sql-xp-cmdshell", files: [".sql"], regex: /\bxp_cmdshell\b/i },
            { id: "sql-execute-dynamic", files: [".sql"], regex: /\bEXECUTE\s+IMMEDIATE\b[^\n]*\|\|/i },
            { id: "config-credential-literal", files: [".yml", ".yaml", ".json"],
              regex: /^\s*["']?(password|passwd|secret|token|api[_-]?key|credential)["']?\s*[:=]\s*["']?(?![\s"'$<{%]|null\b|true\b|false\b|none\b|example\b|placeholder\b|changeme\b|test\b|dummy\b)[^\s"']{8,}/i }
        ];
        for (const file of nonJava) {
            const blob = run("git", ["cat-file", "blob", file.oid],
                { label: "git cat-file", encoding: "utf8" }).stdout;
            const lines = blob.split(/\r?\n/);
            for (const rule of NON_JAVA_RULES) {
                if (!rule.files.some(ext => file.lower.endsWith(ext))) continue;
                for (let index = 0; index < lines.length; index++) {
                    if (rule.regex.test(lines[index])) {
                        nonJavaBlocking.push({
                            rule: rule.id, file: file.path, line: index + 1,
                            snippet: lines[index].trim().slice(0, 120)
                        });
                    }
                }
            }
        }
        if (java.length === 0 && nonJava.length === 0) {
            if (jsonOut) await writeFile(jsonOut, JSON.stringify({
                schema: "billing-security-gate/v1", result: "PASS", stagedFiles: staged.length,
                javaFiles: 0, nonJavaFiles: 0,
                note: "no staged Java or scannable non-Java source; static checks not applicable"
            }, null, 2) + "\n");
            console.log("BSG_OK staged=" + staged.length + " java=0 nonjava=0");
            return;
        }
        if (java.length === 0) {
            for (const finding of nonJavaBlocking) {
                console.error("BSG_FINDING " + finding.rule + "@" + finding.file + ":" +
                    finding.line + " " + finding.snippet);
            }
            if (jsonOut) await writeFile(jsonOut, JSON.stringify({
                schema: "billing-security-gate/v1",
                result: nonJavaBlocking.length === 0 ? "PASS" : "BLOCK",
                stagedFiles: staged.length, javaFiles: 0, nonJavaFiles: nonJava.length,
                nonJavaBlocking
            }, null, 2) + "\n");
            if (nonJavaBlocking.length > 0) {
                fail("blocking non-Java findings=" + nonJavaBlocking.length + " first=" +
                    nonJavaBlocking[0].rule + "@" + nonJavaBlocking[0].file + ":" +
                    nonJavaBlocking[0].line, 2);
            }
            console.log("BSG_OK staged=" + staged.length + " java=0 nonjava=" + nonJava.length);
            return;
        }

        const registry = await loadExceptions();
        const sqlResult = run("java", [sqlCheck, scratch, process.env.BILLING_SECURITY_CLASSPATH || scratch],
            { label: "SQL checker", timeout: 180000, allowStatus: [2] });
        const sql = String(sqlResult.stdout || "").trim();
        const sqlMatch = /^R7_SQL_COMPLETE (\d+) (\d+) (\d+)$/m.exec(sql);
        if (!sqlMatch || Number(sqlMatch[1]) !== java.length) fail("SQL checker coverage incomplete");
        const r7Reviews = [];
        const sinkSites = new Map();
        for (const line of sql.split(/\r?\n/)) {
            const match = /^REVIEW ([\s\S]+):(\d+) JDBC query text not proven constant$/.exec(line);
            if (match) r7Reviews.push({ file: match[1].replaceAll("\\", "/"), line: Number(match[2]) });
            const sink = /^SINK ([\s\S]+):(\d+) (PROVEN|REVIEW)$/.exec(line);
            if (sink) {
                const key = sink[1].replaceAll("\\", "/") + ":" + sink[2];
                const site = sinkSites.get(key) || { count: 0, allProven: true };
                site.count += 1;
                site.allProven = site.allProven && sink[3] === "PROVEN";
                sinkSites.set(key, site);
            }
        }
        const normalizeFromScratch = path => {
            const normalized = String(path).replaceAll("\\", "/");
            const root = scratch.replaceAll("\\", "/").replace(/\/$/, "");
            return normalized.startsWith(root + "/") ? normalized.slice(root.length + 1) : normalized;
        };
        const today = new Date().toISOString().slice(0, 10);
        const exceptionsApplied = [];
        const exceptionsBlocked = [];
        const matchedExceptions = new Set();
        for (const review of r7Reviews) {
            const entry = registry.entries.find(candidate =>
                candidate.file === review.file && candidate.line === review.line);
            let reason = "";
            if (!entry) {
                reason = "R7_UNPROVEN_SQL";
            } else {
                matchedExceptions.add(entry.id);
                const content = javaText.get(review.file);
                const lines = content === undefined ? [] : content.split(/\r?\n/);
                const actual = review.line <= lines.length ? sha256(lines[review.line - 1].trim()) : "";
                if (actual !== entry.statementSha256) reason = "R7_EXCEPTION_HASH_MISMATCH";
                else if (entry.approval !== "APPROVED") reason = "R7_EXCEPTION_PENDING_APPROVAL";
                else if (entry.expiresAt < today) reason = "R7_EXCEPTION_EXPIRED";
            }
            if (reason) exceptionsBlocked.push({ id: entry ? entry.id : null,
                file: review.file, line: review.line, reason });
            else exceptionsApplied.push({ id: entry.id, file: review.file, line: review.line });
        }
        const stagedJavaFiles = new Set(java.map(file => file.path.replaceAll("\\", "/")));
        const staleExceptions = registry.entries
            .filter(entry => stagedJavaFiles.has(entry.file) && !matchedExceptions.has(entry.id))
            .map(entry => entry.id);
        if (staleExceptions.length > 0) {
            fail("stale R7 exception entries for staged files: " + staleExceptions.join(","));
        }

        let semgrepWarnings = 0;
        const blocking = [];
        const semgrepAdvisory = [];
        for (const file of java) {
            const output = run(core, ["-rules", rules, "-json_nodots", "-lang", "java",
                join(scratch, file.path)], { label: "semgrep-core " + file.path }).stdout;
            let parsed;
            try {
                parsed = JSON.parse(output);
            } catch {
                fail("semgrep-core returned malformed JSON for " + file.path);
            }
            if (!Array.isArray(parsed.results) || !Array.isArray(parsed.errors)) {
                fail("semgrep-core returned incomplete result for " + file.path);
            }
            if (parsed.errors.length > 0) {
                fail("semgrep-core analysis error for " + file.path + ": " +
                    String(parsed.errors[0].message || "unknown").slice(0, 160));
            }
            // semgrep-core's JSON omits the rule severity; all local rules are treated
            // as blocking unless the authoritative R7 layer proved every JDBC sink on
            // the same line constant (syntactic fast-layer false positive reconciliation).
            for (const finding of parsed.results) {
                const relative = normalizeFromScratch(finding.path);
                const line = finding.start?.line ?? 0;
                const site = sinkSites.get(relative + ":" + line);
                const sqlRule = String(finding.check_id).startsWith("billing-java-sql-");
                let advisory = false;
                if (sqlRule && site && site.allProven && site.count > 0) {
                    const text = javaText.get(relative) || "";
                    const sourceLine = text.split(/\r?\n/)[line - 1] || "";
                    const calls = (sourceLine.match(
                        /\.(prepareStatement|prepareCall|executeQuery|executeUpdate|executeLargeUpdate|execute|addBatch)\s*\(/g) || []).length;
                    advisory = calls > 0 && calls === site.count;
                }
                if (advisory) {
                    semgrepAdvisory.push({ rule: finding.check_id, file: relative, line });
                } else {
                    blocking.push(finding);
                }
            }
        }
        if ((run("git", ["write-tree"], { label: "git write-tree" }).stdout.trim()) !== tree) {
            fail("index changed during security scan");
        }
        const result = {
            schema: "billing-security-gate/v1",
            result: (blocking.length === 0 && nonJavaBlocking.length === 0
                && exceptionsBlocked.length === 0) ? "PASS" : "BLOCK",
            stagedFiles: staged.length,
            javaFiles: java.length,
            nonJavaFiles: nonJava.length,
            sqlSinks: Number(sqlMatch[2]),
            r7Reviews,
            r7ExceptionsApplied: exceptionsApplied,
            r7ExceptionsBlocked: exceptionsBlocked,
            semgrepBlocking: blocking.map(finding => ({
                rule: finding.check_id,
                file: normalizeFromScratch(finding.path),
                line: finding.start?.line ?? 0
            })),
            semgrepAdvisory,
            nonJavaBlocking,
            semgrepWarnings,
            semgrepErrors: 0,
            coverage: "static checks over staged Java (semgrep+R7) and staged " +
                "ps1/fxml/sql/yml/yaml/json/cmd/bat files",
            limitations: [
                "Semgrep rules are local and intentionally limited.",
                "R7SqlCheck is conservative but not a complete interprocedural taint engine.",
                "R7 exceptions are hash-bound to the exact staged line, approval-gated, " +
                "expire, and can never except Semgrep findings.",
                "Non-Java rules are token-level patterns; comments in scanned files may " +
                "in principle match (accepted after zero-false-positive repository survey).",
                "Dependency CVE and runtime authorization are separate controls."
            ]
        };
        if (jsonOut) await writeFile(jsonOut, JSON.stringify(result, null, 2) + "\n");
        if (nonJavaBlocking.length > 0) {
            for (const finding of nonJavaBlocking) {
                console.error("BSG_FINDING " + finding.rule + "@" + finding.file + ":" +
                    finding.line + " " + finding.snippet);
            }
        }
        for (const finding of exceptionsBlocked) {
            console.error("BSG_FINDING r7@" + finding.file + ":" + finding.line +
                " " + finding.reason + (finding.id ? " (" + finding.id + ")" : ""));
        }
        if (blocking.length > 0 || nonJavaBlocking.length > 0 || exceptionsBlocked.length > 0) {
            const first = blocking.length > 0
                ? blocking[0].check_id + "@" + blocking[0].path + ":" +
                    (blocking[0].start?.line || 0)
                : nonJavaBlocking.length > 0
                    ? nonJavaBlocking[0].rule + "@" + nonJavaBlocking[0].file + ":" +
                        nonJavaBlocking[0].line
                    : "r7@" + exceptionsBlocked[0].file + ":" + exceptionsBlocked[0].line +
                        " " + exceptionsBlocked[0].reason;
            fail("blocking findings=" + (blocking.length + nonJavaBlocking.length +
                exceptionsBlocked.length) + " first=" + first, 2);
        }
        console.log("BSG_OK staged=" + staged.length + " java=" + java.length +
            " nonjava=" + nonJava.length + " sqlSinks=" + sqlMatch[2] +
            " r7Exceptions=" + exceptionsApplied.length +
            " semgrepAdvisory=" + semgrepAdvisory.length +
            " semgrepWarnings=" + semgrepWarnings);
    } finally {
        await rm(scratch, { recursive: true, force: true });
    }
}
main().catch(error => fail(error.message));
