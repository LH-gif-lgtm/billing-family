import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { mkdtemp, rm, writeFile, readFile, stat, chmod, mkdir } from "node:fs/promises";
import { dirname, join, resolve } from "node:path";
import { tmpdir } from "node:os";
import { fileURLToPath } from "node:url";
import { createHash } from "node:crypto";

const here = dirname(fileURLToPath(import.meta.url));
const repo = resolve(here, "..", "..");
const gate = join(here, "BillingSecurityGate.mjs");
const rules = join(here, "semgrep", "java-security.yml");
const sqlCheck = join(repo, "tools", "security", "R7SqlCheck.java");
const core = join(process.env.USERPROFILE || process.env.HOME || ".",
    ".zcode", "mimosa-runtime", "semgrep-1.136.0", "Lib", "site-packages",
    "semgrep", "bin", "semgrep-core.exe");
const root = await mkdtemp(join(tmpdir(), "billing-bsg-controls-"));
const env = { ...process.env, BILLING_SECURITY_CLASSPATH: root };
async function realHookFingerprint() {
    const hookPath = join(repo, ".git", "hooks", "pre-commit");
    try {
        const bytes = await readFile(hookPath);
        return createHash("sha256").update(bytes).digest("hex");
    } catch {
        return "ABSENT";
    }
}
const realHookBefore = await realHookFingerprint();
function shQuote(value) { return "'" + value.replaceAll("\\", "/").replaceAll("'", "'\"'\"'") + "'"; }
function run(command, args, cwd = root, extra = {}) {
    return spawnSync(command, args, {
        cwd, encoding: "utf8", env: { ...env, ...extra }, timeout: 180000,
        maxBuffer: 64 * 1024 * 1024, windowsHide: true, shell: false
    });
}
function ok(result, label) {
    assert.equal(result.status, 0, label + ": " + (result.stderr || result.stdout));
    return String(result.stdout || "").trim();
}
function git(...args) { return run("git", args); }
async function commit(files, message) {
    for (const [path, content] of Object.entries(files)) {
        await writeFile(join(root, path), content);
        ok(git("add", "--", path), "git add " + path);
    }
    return git("commit", "-m", message);
}
const safeSql = `import java.sql.*; final class SafeProbe { void run(Connection db,String id) throws Exception { var ps=db.prepareStatement("SELECT * FROM demo WHERE id=?"); ps.setString(1,id); } }`;
const fixedSql = `import java.sql.*; final class FixedProbe { void run(Connection db) throws Exception { db.prepareStatement("SELECT * FROM demo"); } }`;
const unsafeSql = `import java.sql.*; final class UnsafeProbe { void run(Connection db,String id) throws Exception { db.prepareStatement("SELECT * FROM demo WHERE id="+id); } }`;
const crossA = `import java.sql.*; final class CrossA { void run(Connection db,String id) throws Exception { db.prepareStatement(CrossB.build(id)); } }`;
const crossB = `final class CrossB { static String build(String id){ return "SELECT * FROM demo WHERE id="+id; } }`;
const weakHash = `import java.security.*; final class WeakHash { void run() throws Exception { MessageDigest.getInstance("MD5"); } }`;
const commandConcat = `final class CommandConcat { void run(String input) throws Exception { Runtime.getRuntime().exec("cmd /c "+input); } }`;
const nonSql = `import java.sql.*; final class NonSql { void run(Connection db,String id) throws Exception { String label="Hi "+id; db.prepareStatement("SELECT * FROM demo"); } }`;

async function expectDenied(files, message, pattern) {
    const before = ok(git("rev-parse", "HEAD"), "head before");
    const result = await commit(files, message);
    assert.equal(result.status, 1, message + " should be denied: " + result.stdout + result.stderr);
    assert.match(result.stdout + result.stderr, pattern, message + " reason");
    assert.equal(ok(git("rev-parse", "HEAD"), "head after"), before, message + " HEAD unchanged");
    ok(git("restore", "--staged", "--", ...Object.keys(files)), "restore staged");
    console.log(message + ": denied; HEAD unchanged");
}
async function expectAccepted(files, message) {
    const result = await commit(files, message);
    assert.equal(result.status, 0, message + ": " + result.stdout + result.stderr);
    assert.match(result.stdout + result.stderr, /BSG_OK/, message + " gate receipt");
    console.log(message + ": accepted");
}
try {
    ok(git("init", "-q"), "git init");
    ok(git("config", "user.name", "BSG controls"), "git config name");
    ok(git("config", "user.email", "bsg@example.invalid"), "git config email");
    ok(git("config", "core.hooksPath", ".git/hooks"), "git hooks path");
    const hook = "#!/bin/sh\nexec " + shQuote(process.execPath) + " " + shQuote(gate) +
        " --repo " + shQuote(root) + " --rules " + shQuote(rules) +
        " --sqlcheck " + shQuote(sqlCheck) + " --core " + shQuote(core) + "\n";
    await writeFile(join(root, ".git", "hooks", "pre-commit"), hook, { mode: 0o700 });
    await chmod(join(root, ".git", "hooks", "pre-commit"), 0o700);
    await writeFile(join(root, "README"), "fixtures\n");
    ok(git("add", "README"), "git add README");
    ok(git("commit", "-m", "initial"), "initial commit");

    await expectAccepted({ "SafeProbe.java": safeSql }, "parameter binding");
    await expectAccepted({ "FixedProbe.java": fixedSql }, "fixed SQL");
    await expectAccepted({ "NonSql.java": nonSql }, "non-SQL concat");
    await expectDenied({ "UnsafeProbe.java": unsafeSql }, "direct SQL concat", /BSG_DENIED|SQL/);
    await expectDenied({ "CrossA.java": crossA, "CrossB.java": crossB }, "cross-file SQL concat", /BSG_DENIED|SQL/);
    await expectDenied({ "WeakHash.java": weakHash }, "MD5", /BSG_DENIED|MD5|blocking/);
    await expectDenied({ "CommandConcat.java": commandConcat }, "command concat", /BSG_DENIED|command|blocking/);

    // G0V2-19 non-Java staged checks (zero-FP repository survey preceded enabling).
    await expectAccepted({ "SafeScript.ps1": "$items | ForEach-Object { Write-Output $_ }\n" },
        "safe powershell");
    await expectDenied({ "EvilScript.ps1": "Invoke-Expression ($cmd + $arg)\n" },
        "powershell Invoke-Expression", /BSG_DENIED|ps-invoke/);
    await expectDenied({ "EvilEncoded.ps1": "powershell -EncodedCommand ZgBvAG8A\n" },
        "powershell encoded command", /BSG_DENIED|ps-encoded/);
    await expectAccepted({ "SafeView.fxml": "<AnchorPane/>\n" }, "safe fxml");
    await expectDenied({ "EvilView.fxml": "<AnchorPane><script>run()</script></AnchorPane>\n" },
        "fxml script tag", /BSG_DENIED|fxml-script/);
    await expectDenied({ "EvilMigration.sql": "EXEC xp_cmdshell 'dir'\n" },
        "sql xp_cmdshell", /BSG_DENIED|xp_cmdshell/);
    await expectDenied({ "EvilConfig.yml": "password: hunter2secret99\n" },
        "config credential literal", /BSG_DENIED|config-credential/);
    await expectAccepted({ "SafeConfig.yml": "password: ${ENV_PASSWORD}\n" },
        "config placeholder accepted");

    // Stage a symlink mode without requiring Windows symlink privilege.
    const targetFile = join(root, "link-target.txt");
    await writeFile(targetFile, "SafeProbe.java");
    const blob = ok(git("hash-object", "-w", targetFile), "hash symlink blob");
    ok(git("update-index", "--add", "--cacheinfo", "120000," + blob + ",Link.java"), "stage symlink mode");
    const beforeSymlink = ok(git("rev-parse", "HEAD"), "head before symlink");
    const symlinkCommit = git("commit", "-m", "symlink fixture");
    assert.equal(symlinkCommit.status, 1, "symlink commit should be denied");
    assert.match(symlinkCommit.stdout + symlinkCommit.stderr, /symbolic link/);
    assert.equal(ok(git("rev-parse", "HEAD"), "head after symlink"), beforeSymlink);
    ok(git("reset", "-q", "--", "Link.java"), "unstage symlink");
    console.log("staged symlink: denied; HEAD unchanged");

    // G0V2-14 exception registry: hash-bound, approval-gated, never covers Semgrep.
    const exceptionFile = join(root, "tools", "security", "r7-exceptions.json");
    async function writeRegistry(entries) {
        await mkdir(join(root, "tools", "security"), { recursive: true });
        await writeFile(exceptionFile, JSON.stringify({
            schema: "billing-r7-exceptions/v1", entries
        }, null, 2));
    }
    function entryFor(id, file, line, content, approval = "APPROVED") {
        return {
            id, file, line,
            statementSha256: createHash("sha256").update(content.trim(), "utf8").digest("hex"),
            rule: "r7-sql-not-proven-constant",
            rationale: "fixture",
            compensatingControls: ["fixture"],
            approval,
            approvedBy: approval === "APPROVED" ? "BSG controls" : null,
            approvedAt: approval === "APPROVED" ? "2026-11-15" : null,
            expiresAt: "2026-12-31"
        };
    }
    const fieldProbe = 'import java.sql.*; final class FieldSqlProbe { private String q = "SELECT * FROM demo"; void run(Connection db) throws Exception { db.prepareStatement(q); } }';
    const tamperedProbe = 'import java.sql.*; final class FieldSqlProbe { private String q = "SELECT * FROM demo2"; void run(Connection db) throws Exception { db.prepareStatement(q); } }';
    const pendingProbe = 'import java.sql.*; final class PendingProbe { private String q = "SELECT 1"; void run(Connection db) throws Exception { db.prepareStatement(q); } }';
    const exceptProbe = 'import java.sql.*; final class ExceptProbe { void run(Connection db, String id) throws Exception { db.prepareStatement("SELECT * FROM demo WHERE id="+id); } }';
    const fixedProbe = 'import java.sql.*; final class FixedProbe2 { void run(Connection db) throws Exception { db.prepareStatement("SELECT 2"); } }';

    await writeRegistry([entryFor("R7-EXC-901", "FieldSqlProbe.java", 1, fieldProbe)]);
    const approved = await commit({ "FieldSqlProbe.java": fieldProbe }, "approved hash-bound exception");
    assert.equal(approved.status, 0, "approved exception commit: " + approved.stdout + approved.stderr);
    assert.match(approved.stdout + approved.stderr, /BSG_OK.*r7Exceptions=1/, "exception receipt");
    console.log("approved hash-bound R7 exception: accepted");

    await writeRegistry([entryFor("R7-EXC-902", "FieldSqlProbe.java", 1, fieldProbe)]);
    await expectDenied({ "FieldSqlProbe.java": tamperedProbe }, "exception hash drift", /HASH_MISMATCH/);

    await writeRegistry([entryFor("R7-EXC-903", "PendingProbe.java", 1, pendingProbe,
        "PENDING_USER_DECISION")]);
    await expectDenied({ "PendingProbe.java": pendingProbe }, "pending exception",
        /EXCEPTION_PENDING_APPROVAL/);

    await writeRegistry([entryFor("R7-EXC-904", "ExceptProbe.java", 1, exceptProbe)]);
    await expectDenied({ "ExceptProbe.java": exceptProbe }, "semgrep cannot be excepted",
        /blocking findings|sql-concat/);

    await writeRegistry([entryFor("R7-EXC-905", "FixedProbe2.java", 1, fixedProbe)]);
    await expectDenied({ "FixedProbe2.java": fixedProbe }, "stale exception",
        /stale R7 exception/);
    await writeRegistry([]);

    // Cross-layer reconciliation: the syntactic layer's constant-shape hit is
    // downgraded only when R7 proves every JDBC sink on the same line.
    const provenLocal = 'import java.sql.*; final class ProvenLocal { void run(Connection db) throws Exception { String table = "demo"; db.prepareStatement("SELECT * FROM " + table); } }';
    const localCommit = await commit({ "ProvenLocal.java": provenLocal }, "proven local concat");
    assert.equal(localCommit.status, 0, "proven local concat: " + localCommit.stdout + localCommit.stderr);
    assert.match(localCommit.stdout + localCommit.stderr, /BSG_OK.*semgrepAdvisory=1/,
        "proven sink reconciliation receipt");
    console.log("proven local concat: accepted as reconciled advisory");

    // Receiver-agnostic syntactic coverage must remain blocking when R7 has no
    // java.sql sink to prove (wrapper executors).
    const wrapperProbe = 'final class WrapperProbe { void run(Dao dao, String user) throws Exception { dao.execute("SELECT * FROM demo WHERE name=" + user); } } final class Dao { void execute(String sql) { } }';
    await expectDenied({ "WrapperProbe.java": wrapperProbe }, "wrapper executor concat",
        /blocking findings|sql-concat/);

    // Tool failure must fail closed, not allow a commit.
    const hookPath = join(root, ".git", "hooks", "pre-commit");
    const realHook = await readFile(hookPath, "utf8");
    const missingCore = join(root, "missing-semgrep-core.exe");
    await writeFile(hookPath, realHook.replace(shQuote(core), shQuote(missingCore)), { mode: 0o700 });
    await writeFile(join(root, "Safe2.java"), safeSql);
    ok(git("add", "Safe2.java"), "add tool-failure fixture");
    const beforeToolFailure = ok(git("rev-parse", "HEAD"), "head before tool failure");
    const toolFailure = git("commit", "-m", "tool failure fixture");
    assert.equal(toolFailure.status, 1, "tool failure should deny commit");
    assert.match(toolFailure.stdout + toolFailure.stderr, /BSG_DENIED|semgrep-core unavailable/);
    assert.equal(ok(git("rev-parse", "HEAD"), "head after tool failure"), beforeToolFailure);
    ok(git("reset", "-q", "--", "Safe2.java"), "unstage tool-failure fixture");
    await writeFile(hookPath, realHook, { mode: 0o700 });
    console.log("semgrep-core unavailable: denied; HEAD unchanged");

    const realHookAfter = await realHookFingerprint();
    assert.equal(realHookAfter, realHookBefore, "real repository hook must remain unchanged");
    console.log("BSG_CONTROLS_VERIFIED realRepoHookUnchanged=true");
} finally {
    await rm(root, { recursive: true, force: true });
}
