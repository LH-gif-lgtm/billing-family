import { spawnSync } from "node:child_process";
import { mkdtemp, mkdir, readFile, rm, stat, writeFile } from "node:fs/promises";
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
    if (result.status !== 0) {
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
        for (const file of java) {
            const blob = run("git", ["cat-file", "blob", file.oid], { label: "git cat-file" }).stdout;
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

        const sql = run("java", [sqlCheck, scratch, process.env.BILLING_SECURITY_CLASSPATH || scratch],
            { label: "SQL checker", timeout: 180000 }).stdout.trim();
        const sqlMatch = /^R7_SQL_COMPLETE (\d+) (\d+) 0$/.exec(sql);
        if (!sqlMatch || Number(sqlMatch[1]) !== java.length) fail("SQL checker coverage incomplete");

        let semgrepWarnings = 0;
        const blocking = [];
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
            // as blocking to stay fail-closed. Advisory rules must not be added here.
            for (const finding of parsed.results) blocking.push(finding);
        }
        if ((run("git", ["write-tree"], { label: "git write-tree" }).stdout.trim()) !== tree) {
            fail("index changed during security scan");
        }
        const result = {
            schema: "billing-security-gate/v1",
            result: (blocking.length === 0 && nonJavaBlocking.length === 0) ? "PASS" : "BLOCK",
            stagedFiles: staged.length,
            javaFiles: java.length,
            nonJavaFiles: nonJava.length,
            sqlSinks: Number(sqlMatch[2]),
            semgrepBlocking: blocking.map(finding => ({
                rule: finding.check_id,
                file: finding.path,
                line: finding.start?.line ?? 0
            })),
            nonJavaBlocking,
            semgrepWarnings,
            semgrepErrors: 0,
            coverage: "static checks over staged Java (semgrep+R7) and staged " +
                "ps1/fxml/sql/yml/yaml/json/cmd/bat files",
            limitations: [
                "Semgrep rules are local and intentionally limited.",
                "R7SqlCheck is conservative but not a complete interprocedural taint engine.",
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
        if (blocking.length > 0 || nonJavaBlocking.length > 0) {
            const first = blocking.length > 0
                ? blocking[0].check_id + "@" + blocking[0].path + ":" +
                    (blocking[0].start?.line || 0)
                : nonJavaBlocking[0].rule + "@" + nonJavaBlocking[0].file + ":" +
                    nonJavaBlocking[0].line;
            fail("blocking findings=" + (blocking.length + nonJavaBlocking.length) +
                " first=" + first, 2);
        }
        console.log("BSG_OK staged=" + staged.length + " java=" + java.length +
            " nonjava=" + nonJava.length + " sqlSinks=" + sqlMatch[2] +
            " semgrepWarnings=" + semgrepWarnings);
    } finally {
        await rm(scratch, { recursive: true, force: true });
    }
}
main().catch(error => fail(error.message));
