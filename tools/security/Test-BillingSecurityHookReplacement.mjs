import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { cp, mkdtemp, mkdir, readFile, rm, writeFile, chmod, stat } from "node:fs/promises";
import { dirname, join, resolve } from "node:path";
import { tmpdir } from "node:os";
import { fileURLToPath } from "node:url";
import { createHash } from "node:crypto";

const here = dirname(fileURLToPath(import.meta.url));
const repo = resolve(here, "..", "..");
const installScript = join(here, "Install-BillingSecurityHook.ps1");
const uninstallScript = join(here, "Uninstall-BillingSecurityHook.ps1");
const core = join(process.env.USERPROFILE || process.env.HOME || ".",
    ".zcode", "mimosa-runtime", "semgrep-1.136.0", "Lib", "site-packages",
    "semgrep", "bin", "semgrep-core.exe");
const root = await mkdtemp(join(tmpdir(), "billing-hook-replacement-"));
const ps = ["-NoProfile", "-ExecutionPolicy", "Bypass", "-File"];
function run(command, args, cwd = root, extra = {}) {
    return spawnSync(command, args, {
        cwd, encoding: "utf8", env: { ...process.env, BILLING_SECURITY_CLASSPATH: cwd, ...extra },
        timeout: 180000, maxBuffer: 64 * 1024 * 1024, windowsHide: true, shell: false
    });
}
function powerShell(args) {
    return run("powershell", [...ps, ...args]);
}
function ok(result, label) {
    assert.equal(result.status, 0, label + ": " + (result.stderr || result.stdout));
    return String(result.stdout || "").trim();
}
function git(...args) { return run("git", args); }
async function hookHash(path) {
    try { return createHash("sha256").update(await readFile(path)).digest("hex"); }
    catch { return "ABSENT"; }
}
async function commit(files, message, extraEnv = {}) {
    for (const [path, content] of Object.entries(files)) {
        const full = join(root, path);
        await mkdir(dirname(full), { recursive: true });
        await writeFile(full, content);
        ok(git("add", "--", path), "git add " + path);
    }
    return run("git", ["commit", "-m", message], root, extraEnv);
}
async function expectAccepted(files, message) {
    const result = await commit(files, message);
    assert.equal(result.status, 0, message + ": " + result.stdout + result.stderr);
    assert.match(result.stdout + result.stderr, /BSG_OK/, message + " gate receipt");
    console.log(message + ": accepted");
}
async function expectDenied(files, message, pattern, extraEnv = {}) {
    const before = ok(git("rev-parse", "HEAD"), "head before");
    const result = await commit(files, message, extraEnv);
    assert.equal(result.status, 1, message + " should be denied: " + result.stdout + result.stderr);
    assert.match(result.stdout + result.stderr, pattern, message + " reason");
    assert.equal(ok(git("rev-parse", "HEAD"), "head after"), before, message + " HEAD unchanged");
    ok(git("restore", "--staged", "--", ...Object.keys(files)), "restore staged");
    console.log(message + ": denied; HEAD unchanged");
}
const safeSql = `import java.sql.*; final class SafeProbe { void run(Connection db,String id) throws Exception { var ps=db.prepareStatement("SELECT * FROM demo WHERE id=?"); ps.setString(1,id); } }`;
const unsafeSql = `import java.sql.*; final class UnsafeProbe { void run(Connection db,String id) throws Exception { db.prepareStatement("SELECT * FROM demo WHERE id="+id); } }`;
const weakHash = `import java.security.*; final class WeakHash { void run() throws Exception { MessageDigest.getInstance("MD5"); } }`;
const realHook = join(repo, ".git", "hooks", "pre-commit");
const realBefore = await hookHash(realHook);
try {
    ok(git("init", "-q"), "git init");
    ok(git("config", "user.name", "Hook replacement controls"), "git config name");
    ok(git("config", "user.email", "hook@example.invalid"), "git config email");
    ok(git("config", "core.hooksPath", ".git/hooks"), "git config hooks");
    await mkdir(join(root, "tools"), { recursive: true });
    await cp(join(repo, "tools", "security"), join(root, "tools", "security"), { recursive: true });
    await writeFile(join(root, "README"), "hook replacement controls\n");
    ok(git("add", "README", "tools"), "git add tools");
    ok(git("commit", "-m", "tools"), "initial commit with tools");

    const sentinel = "#!/bin/sh\nexit 0\n";
    const hooksDir = join(root, ".git", "hooks");
    await mkdir(hooksDir, { recursive: true });
    await writeFile(join(hooksDir, "pre-commit"), sentinel, { mode: 0o700 });
    await chmod(join(hooksDir, "pre-commit"), 0o700);
    const sentinelHash = await hookHash(join(hooksDir, "pre-commit"));

    const install = powerShell([installScript, "-Repo", root, "-Apply",
        "-ApproveToken", "I_APPROVE_G0_SECURITY_HOOK_REPLACEMENT"]);
    const installText = ok(install, "install hook");
    assert.match(installText, /installedSha256=/);
    const backupDir = /backupDir=(.+)/.exec(installText)?.[1]?.trim();
    assert.ok(backupDir, "install receipt backupDir");
    assert.equal(await hookHash(join(backupDir, "pre-commit")), sentinelHash, "old hook backup hash");
    console.log("hook install: PASS; old hook backed up");

    await expectAccepted({ "Safe.java": safeSql }, "normal commit");
    await expectDenied({ "Unsafe.java": unsafeSql }, "SQL injection", /BSG_DENIED|SQL/);
    await expectDenied({ "WeakHash.java": weakHash }, "weak crypto", /BSG_DENIED|MD5|blocking/);

    const linkBlob = ok(git("hash-object", "-w", "--stdin"), "hash symlink blob");
    ok(git("update-index", "--add", "--cacheinfo", "120000," + linkBlob + ",Link.java"), "stage symlink");
    const beforeLink = ok(git("rev-parse", "HEAD"), "head before symlink");
    const linkCommit = git("commit", "-m", "symlink");
    assert.equal(linkCommit.status, 1, "symlink commit should fail");
    assert.match(linkCommit.stdout + linkCommit.stderr, /symbolic link/);
    assert.equal(ok(git("rev-parse", "HEAD"), "head after symlink"), beforeLink);
    ok(git("reset", "-q", "--", "Link.java"), "unstage symlink");
    console.log("symlink: denied; HEAD unchanged");

    const missing = join(root, "missing-semgrep-core.exe");
    await expectDenied({ "MissingTool.java": safeSql }, "tool missing",
        /semgrep-core unavailable|BSG_DENIED/, { BILLING_SECURITY_CORE: missing });

    const fakeSqlCheck = join(root, "FakeSqlCheck.java");
    await writeFile(fakeSqlCheck,
        'public class FakeSqlCheck { public static void main(String[] a) { System.out.println("R7_SQL_COMPLETE 0 0 0"); } }');
    await expectDenied({ "IncompleteOutput.java": safeSql }, "incomplete SQL output",
        /coverage incomplete|BSG_DENIED/, { BILLING_SECURITY_SQLCHECK: fakeSqlCheck });

    const goodHook = await readFile(join(hooksDir, "pre-commit"));
    await writeFile(join(hooksDir, "pre-commit"), "#!/bin/sh\nexit 9\n", { mode: 0o700 });
    const beforeCorrupt = ok(git("rev-parse", "HEAD"), "head before corrupt hook");
    await writeFile(join(root, "CorruptHook.java"), safeSql);
    ok(git("add", "CorruptHook.java"), "add corrupt-hook fixture");
    const corruptResult = git("commit", "-m", "corrupt hook");
    assert.equal(corruptResult.status, 1, "corrupt hook must reject");
    assert.equal(ok(git("rev-parse", "HEAD"), "head after corrupt hook"), beforeCorrupt);
    ok(git("reset", "-q", "--", "CorruptHook.java"), "unstage corrupt-hook fixture");
    await writeFile(join(hooksDir, "pre-commit"), goodHook, { mode: 0o700 });
    console.log("corrupt hook: denied; HEAD unchanged");

    const uninstall = powerShell([uninstallScript, "-Repo", root, "-BackupDir", backupDir]);
    ok(uninstall, "uninstall hook");
    assert.equal(await hookHash(join(hooksDir, "pre-commit")), sentinelHash, "old hook restored");
    console.log("hook rollback: PASS; old hook hash restored");

    // Fresh checkout with spaces and Chinese in the path.
    const clone = await mkdtemp(join(tmpdir(), "billing clone 安全 门禁 "));
    await rm(clone, { recursive: true, force: true });
    const cloneResult = run("git", ["clone", root, clone], tmpdir());
    ok(cloneResult, "git clone fresh checkout");
    ok(run("git", ["config", "user.name", "Fresh checkout"], clone), "clone user name");
    ok(run("git", ["config", "user.email", "fresh@example.invalid"], clone), "clone user email");
    const cloneInstall = powerShell([installScript, "-Repo", clone, "-Apply",
        "-ApproveToken", "I_APPROVE_G0_SECURITY_HOOK_REPLACEMENT"]);
    ok(cloneInstall, "install hook in fresh checkout");
    await writeFile(join(clone, "FreshSafe.java"), safeSql);
    ok(run("git", ["add", "FreshSafe.java"], clone), "clone add safe");
    const freshSafe = run("git", ["commit", "-m", "fresh safe"], clone);
    assert.equal(freshSafe.status, 0, "fresh checkout safe commit: " + freshSafe.stdout + freshSafe.stderr);
    await writeFile(join(clone, "FreshUnsafe.java"), unsafeSql);
    ok(run("git", ["add", "FreshUnsafe.java"], clone), "clone add unsafe");
    const freshUnsafe = run("git", ["commit", "-m", "fresh unsafe"], clone);
    assert.equal(freshUnsafe.status, 1, "fresh checkout unsafe must be denied");
    console.log("fresh checkout spaces/Chinese: safe accepted; unsafe denied");

    assert.equal(await hookHash(realHook), realBefore, "real repository hook unchanged");
    console.log("HOOK_REPLACEMENT_CONTROLS_VERIFIED realRepoHookUnchanged=true");
    await rm(clone, { recursive: true, force: true });
} finally {
    await rm(root, { recursive: true, force: true });
}
