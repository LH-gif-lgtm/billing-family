# P5-R8 主线 A：安全收口验收报告

本轮完成原 ZCode Git Hook 的真实部署与控制组验证；符号链接特权仍缺失（用户侧操作）；跨文件扫描以 R7 补充门禁 + Mimosa 深扫双重取证。

## 1. Git Hook 部署（原 scanner_enobufs 阻断项）

**状态：已部署、已验证。**

根因回顾：`scanner_enobufs` 来自同步 `spawnSync` 输出缓冲溢出（默认 maxBuffer 约 1 MB），扫描大仓库时进程输出被截断，Mimosa 得不到完整扫描结论。厂商钩子是密封保护资产（`git-gate-hook.mjs.mimosa`，经 `protected-loader.cjs` 加载），不可修改；修复路径是用文件型 stdio 的补充通道部署并验证仓库级门禁。

部署方式（`tools/trade/R8DeployGitGate.mjs`，子进程调用厂商 CLI，可逆）：

```text
node cli.js git-gate install --repo C:\Users\L.L\Desktop\billing
✓ Mimosa Git 门禁已安装：C:\Users\L.L\Desktop\billing\.git\hooks
  模式：高危阻断；覆盖 pre-commit / pre-push
```

`git-gate status --json`：`pre-commit installed=true`、`pre-push installed=true`、`preservedHook=false`。

本轮 887019e 之后的每一次真实提交都会经过该 pre-commit 门禁扫描暂存区 Java 内容；高危阻断、运行时异常失败开放（避免卡死 Git）。

## 2. 门禁控制组验证（R7GateTest + R7GitGate）

`node tools/trade/R7GateTest.mjs <mimosa cli>` 在一次性仓库中通过真实 `git commit` 执行：

SQL 注入控制组（14 例）：

| 用例 | 结果 |
|---|---|
| 参数绑定 | 接受 |
| 直接拼接 / 局部变量拼接 / 多变量拼接 | 阻断，HEAD 不变 |
| 方法返回拼接 / 跨类拼接 / 跨文件（两文件）/ 方法参数拼接 / 字段拼接 | 阻断，HEAD 不变 |
| 固定 SQL / 受信常量 / 标识符白名单拼接 / 非 SQL 拼接 | 接受 |
| 暂存区危险 / 工作区安全 | 阻断（只看暂存区内容） |

故障注入控制组（fail-closed 验证）：扫描器非零退出、超时、输出截断、结果不完整 → 全部拒绝提交；3 MB stdout + 2 MB stderr 大输出用例接受——这正是 `scanner_enobufs` 的场景，文件型 stdio 通道不再溢出。恢复真实厂商扫描后正常接受。

结论：仓库级 Git 门禁对跨文件数据流（跨类、跨文件工厂方法）同样阻断；门禁本身在大输出下完整可用。**Git Hook `scanner_enobufs` 由 NOT_VERIFIED 转为 VERIFIED（仓库级）。**

说明：ZCode 会话内 PreToolUse 钩子（客户端插件层）仍可能在超大提交前报告 `scanner_enobufs` 兼容放行——那是密封厂商代码的会话层缓冲限制，本轮无法修改；仓库级门禁已提供可强制执行的等价防线，且为逐提交阻断。

## 3. Windows 真实符号链接

**状态：仍 SKIPPED / NOT_VERIFIED（用户侧特权缺失）。**

本会话实测：`mklink` 返回"你没有足够的权限执行此操作"。当前 shell 无 `SeCreateSymbolicLinkPrivilege`。需要用户在管理员控制台执行一次（或给账户加特权）后重跑符号链接用例。本轮不伪造该结果。

## 4. Mimosa 跨文件深扫（新提交链 HEAD）

**状态：已完成，仍 INCONCLUSIVE / PARTIAL，维持不准入。**

深扫在 R8 智能分析提交 `887019e` 之后的工作区执行（封印 `sha256:c3693d621bf88f5b293b7dacaa6a5123d5cd1ca36c272aedb2456ccc47f2b5ac`，scanId `scan-2026-11-10T21-25-01.575Z-10bac97c9ee0`）：

```text
completeness=partial, runStatus=inconclusive
source: selectedFiles=664, parsedFiles=664, truncated=false, readFailures=0, parseFailures=0
pathAnalysis: not_applicable（functions=0, callEdges=0, traces=0）
threatModel: partial（entryPoints=0, principals=0, authorizationSurfaces=0）
findings=0；依赖扫描 completed：13 packages，0 matched advisories
```

664 个源文件全部解析成功、无截断，但调用图/路径分析阶段在本机引擎下仍为 `not_applicable`——跨文件可达性无法由 Mimosa 静态深扫证明。该缺口属于引擎侧限制，与 R4-R2 结论一致，不因本轮提交而改变。

补充证据：R7GitGate 补充通道的跨类/跨文件注入用例被真实 git 提交阻断（见第 2 节），这证明仓库级防线的跨文件拦截能力，但不等同于 Mimosa deep 全量覆盖。按任务书规则，Gate 0 此项维持 BLOCKED。

## 5. 依赖复核

- Logback CVE-2026-13006：运行时树 1.5.34 受影响版本；Janino 不在运行时依赖树中，实际触发面未确认；升级需专项回归（影响面：正式模块日志配置），本轮不混入原型提交，保持记录待办。
- 原型模块依赖仅 JavaFX + 测试框架，无新增第三方依赖。

## 6. Gate 0 记分板（本轮后）

| 阻断项 | R4-R2 状态 | R8 本轮状态 |
|---|---|---|
| 原 ZCode Git Hook（scanner_enobufs） | NOT_VERIFIED | **VERIFIED（仓库级部署 + 控制组通过）** |
| Windows 符号链接 | 2/2 SKIPPED | SKIPPED（特权仍缺，用户操作） |
| Mimosa 跨文件覆盖 | partial / inconclusive | 重跑后仍 partial / inconclusive（callEdges=0） |
| 旧财务报表完整 UI 链 | 缺入口 | 未变（不在本轮范围） |
| 原生保存框异常矩阵 | 未全覆盖 | 未变（不在本轮范围） |

**Gate 0 维持 BLOCKED，但阻断项从 5 个减少到 4 个；Hook 项闭环。**
