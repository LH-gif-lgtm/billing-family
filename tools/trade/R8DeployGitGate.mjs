// R8 主线 A：把厂商 Mimosa git-gate 部署到 billing 仓库（pre-commit + pre-push）。
// 通过子进程调用厂商 CLI，安装可逆（uninstall 恢复备份）。
// 运行：node tools/trade/R8DeployGitGate.mjs
import { spawnSync } from "node:child_process";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
const repo = resolve(join(here, "..", ".."));
const cli = process.env.MIMOSA_CLI?.trim() ||
    join(process.env.USERPROFILE ?? "", ".zcode", "cli", "plugins", "cache", "zcode-plugins-official",
        "mimosa", "1.0.3", "payload", "dist", "cli.js");
const env = { ...process.env, MIMOSA_NO_RULE_UPDATE: "1" };

const run = (args, label) => {
    const result = spawnSync(process.execPath, [cli, ...args], { cwd: repo, env, encoding: "utf8", maxBuffer: 1 << 26 });
    if (result.status !== 0) {
        console.error(label + " failed: exit=" + result.status + " " + (result.stderr ?? "").slice(0, 400));
        process.exit(1);
    }
    console.log(label + ":\n" + (result.stdout ?? "").trim());
};

run(["git-gate", "install", "--repo", repo], "install");
run(["git-gate", "status", "--json", "--repo", repo], "status");
