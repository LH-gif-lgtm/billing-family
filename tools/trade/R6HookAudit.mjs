import { spawn, spawnSync } from "node:child_process";
import { mkdtempSync, openSync, closeSync, readFileSync, writeFileSync, statSync } from "node:fs";
import { tmpdir } from "node:os";
import { resolve, join } from "node:path";
import { strict as assert } from "node:assert";

// Dangerous fixtures are never executed or added to Billing; the disposable repo tests real commits.
const [cliArg] = process.argv.slice(2);
const root = mkdtempSync(join(tmpdir(), "billing-r6-gitstress-"));
const cli = resolve(cliArg);
console.log("auditOutput=" + root);
const env = { ...process.env, MIMOSA_ENGINE: "native", MIMOSA_NO_RULE_UPDATE: "1" };
const command = (file, args) => spawnSync(file, args, { cwd: root, env, encoding: "utf8", maxBuffer: 1 << 20 });
const check = (file, args) => {
  const result = command(file, args);
  assert.equal(result.status, 0, String(result.error ?? result.stderr));
  return result;
};
check("git", ["init", "-q"]);
check("git", ["config", "user.name", "R6 synthetic"]);
check("git", ["config", "user.email", "r6@example.invalid"]);
check(process.execPath, [cli, "git-gate", "install"]);
const status = check(process.execPath, [cli, "git-gate", "status"]);
console.log(status.stdout.trim());
writeFileSync(join(root, "Safe.java"), "class Safe { int plus(int a, int b) { return a + b; } }\n");
check("git", ["add", "--", "Safe.java"]);
const safe = check("git", ["commit", "-m", "synthetic safe control"]);
const before = check("git", ["rev-parse", "HEAD"]).stdout.trim();
console.log("safe git=" + safe.status + " staged=1 " + safe.stderr.trim());

const injection = (name, count) => "import java.sql.*;\nclass " + name + " {\n"
  + Array.from({ length: count }, (_, i) => "  Object read" + i + "(Connection db, String untrusted) throws SQLException {"
      + " return db.createStatement().executeQuery(\"SELECT * FROM demo_" + i + " WHERE id=\" + untrusted); }\n").join("")
  + "}\n";
writeFileSync(join(root, "UnsafeLocal.java"), "import java.sql.*;\nclass UnsafeLocal { Object read(Connection db, String untrusted) throws SQLException { String sql = \"SELECT * FROM demo WHERE id=\" + untrusted; return db.prepareStatement(sql); }}\n");
check("git", ["add", "--", "UnsafeLocal.java"]);
const local = command("git", ["commit", "-m", "synthetic local-variable risk control"]);
console.log("local-variable dangerous git=" + local.status + " " + local.stderr.trim());
if (local.status !== 0) check("git", ["restore", "--staged", "--", "UnsafeLocal.java"]);
const beforeDirect = check("git", ["rev-parse", "HEAD"]).stdout.trim();
writeFileSync(join(root, "UnsafeDirect.java"), injection("UnsafeDirect", 1));
check("git", ["add", "--", "UnsafeDirect.java"]);
const blocked = command("git", ["commit", "-m", "synthetic risky control"]);
const unchanged = check("git", ["rev-parse", "HEAD"]).stdout.trim() === beforeDirect;
console.log("direct dangerous git=" + blocked.status + " staged=1 unchanged-head=" + unchanged + " " + blocked.stderr.trim());

const samples = [];
for (let i = 0; i < 42; i++) {
  const name = "Stress" + i;
  writeFileSync(join(root, name + ".java"), injection(name, 28));
  samples.push(name + ".java");
}
const scan = [cli, "scan", ...samples, "--json-batch", "--no-triage", "--no-ignore-comments", "--fail-on", "high"];
const bounded = spawnSync(process.execPath, scan, { cwd: root, env, maxBuffer: 32 * 1024 });
console.log("bounded output error=" + bounded.error?.code + " status=" + bounded.status
  + " capturedBytes=" + bounded.stdout?.length);
assert.equal(bounded.error?.code, "ENOBUFS", "the controlled buffer-overflow mechanism was not reproduced");
const stdout = join(root, "stress-scan.json");
const stderr = join(root, "stress-stderr.txt");
const outFd = openSync(stdout, "wx");
const errFd = openSync(stderr, "wx");
let exit;
try {
  exit = await new Promise((resolve, reject) => {
    const child = spawn(process.execPath, scan, { cwd: root, env, stdio: ["ignore", outFd, errFd] });
    const timer = setTimeout(() => child.kill(), 60_000);
    child.once("error", error => { clearTimeout(timer); reject(error); });
    child.once("close", (code, signal) => { clearTimeout(timer); resolve({ code, signal }); });
  });
} finally { closeSync(outFd); closeSync(errFd); }
const items = JSON.parse(readFileSync(stdout, "utf8"));
assert(Array.isArray(items), "batch result must be a complete JSON array");
assert.equal(exit.code, 2);
assert.equal(items.length, samples.length);
console.log("streamed exit=" + exit.code + " files=" + items.length + " bytes=" + statSync(stdout).size
  + " high=" + items.flatMap(i => i.findings ?? []).filter(i => i.severity === "high").length);
if (local.status === 0 || blocked.status === 0 || !unchanged || (local.status !== 0 && before !== beforeDirect)) process.exitCode = 2;
