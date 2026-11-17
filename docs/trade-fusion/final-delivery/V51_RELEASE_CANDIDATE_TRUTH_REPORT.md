# V5.1 发行候选真实性报告

- 审计日期：2026-11-17
- 审计对象：`build/r12-portable/BillingRC-2.1.0-portable.zip`
- **V6.0 更新**：本文对应 V5.1 候选 `e32d7e87…`（不含现代工作台）。V6.0 已批准 C 并重建候选
  `468add90…`（JAR `d247724e…`，含现代工作台/25 数据集/决策中心），见 `V6_FINAL_DELIVERY_REPORT.md`。
- 审计方式：独立核对 Git、ZIP 内容、JAR 类清单、运行时、启动冒烟、来源校验；不信任历史报告。

## 1. 候选身份（当前有效）

| 属性 | 值 |
|---|---|
| ZIP | `build/r12-portable/BillingRC-2.1.0-portable.zip` |
| ZIP SHA-256 | `e32d7e8795160f151ee358097fb48fb447edfebbec608fe7d0a82de477383c0e` |
| ZIP 字节数 | 75 607 560 |
| ZIP 条目 | 201 |
| sourceCommit | `51af6580a05666cca8cca2c146a513799350cfe8` |
| 正式源码等价点 | `1f3ffa89d549b04f3f8cb9347d4e93ed2206f220` |
| 应用 JAR SHA-256 | `92e3a83154c2f08e1b3053309eb30742ce4ba6d58df74c03b4b42336f0a1cd6e` |
| 运行时 | Eclipse Temurin 21.0.13+9 |
| Schema | v17 |
| 入口 | `BillingRC.exe` → `com.billing.Launcher` |

**旧候选说明**：V5.0 的 `21386f6b…` 因包内 `USER_GUIDE.md` 与实际 GUI 不一致，已被本候选替换；
旧 app-image/ZIP 归档于 `build/archive/r12-*-v50-final/`，未删除。

## 2. 源码与载荷差异（1f3ffa8 → 51af658）

| 范围 | 文件数 | 结论 |
|---|---|---|
| `src/main` + `pom.xml` | **0** | 正式业务源码零差异 |
| `p5-modern` | 12 | dev/测试模块（适配器会话加固、V4.9/V5.1 测试） |
| `docs` | 32 | V49/V50/V51 文档、证据与包内用户指南 |
| 合计 | 44 | 无未纳入候选的业务源码修改 |

- `git diff 1f3ffa8 51af658 -- src/main pom.xml` 为空；
- `Verify-RcProvenance.ps1`：`sourceCommit=51af6580…`、`repoHead=51af6580…`、
  `formalSourceDiff=UNCHANGED`、`RC_PROVENANCE_VERIFIED`（233 哈希 / 0 失败）。

## 3. JAR/ZIP 内容真实性

- ZIP 必需要素存在：`BillingRC.exe`、`app/billing.jar`、`runtime/bin/server/jvm.dll`、
  `USER_GUIDE.md`、`THIRD_PARTY_NOTICES.md`；
- ZIP 内 `app/billing.jar` SHA-256 与构建目录 JAR 一致：`92e3a831…`；
- JAR 内 **0 个**现代工作台/25 数据集/决策中心类（`billingmodern`、`formal/isolated`、
  `UnifiedProductShell`、`DatasetBrowser`、`DecisionCenter`、`ReportWorkspace` 均无匹配）；
- JAR `Main-Class: com.billing.Launcher`，`Implementation-Version: 2.1.0`；
- 根 `pom.xml` 无 p5-modern 模块/依赖，正式构建不会打入 dev 模块。

## 4. 可重现构建（V5.1 重建）

| 构建 | 结果 |
|---|---|
| #1（`51af658`） | ZIP `e32d7e87…`，201 项 |
| #2（独立重新 jpackage） | ZIP `e32d7e87…`，201 项 |
| `cmp` | **ZIP_IDENTICAL**（逐字节一致） |
| JAR | 两次均 `92e3a831…` |

构建过程中第一次 ZIP#2 因 Windows 文件占用导致时间戳设置失败，删除输出目录后原样重试成功；
根因是构建环境文件锁，不是构建不可重现（同类 ZIP 两次哈希一致）。

## 5. 实际 ZIP 启动冒烟（不是 IDE/Maven 入口）

使用解压后的 ZIP 内 `app/billing.jar + app/lib`，以同版本 Temurin 运行时、隔离
`%LOCALAPPDATA%` 沙箱、严格 ACL 启动：

| 检查 | 结果 |
|---|---|
| 进程退出码 | **0** |
| 数据库初始化 | Schema v17，0 笔账单 |
| 主窗口 | 已显示（1440×900） |
| 首页加载 | 总览页已加载 |
| 自动备份 | 生成 `AUTO_DAILY` 备份 |
| 关闭 | 正常关闭，数据库已关闭 |
| 文件 | 沙箱内生成 `billing.db`；真实账本未触碰 |

说明：该冒烟使用应用内置 `billing.smoke.exitAfterSeconds`（正式代码路径），跳过人工登录输入；
登录/窗口/业务链路由 `TradeGuiE2ETest` 21 项真实窗口测试覆盖（同一 JAR 源码）。

## 6. 真实性结论（逐条回答）

| # | 问题 | 结论 |
|---|---|---|
| 1 | ZIP 是否来自对应源码 | **是**：sourceCommit 存在，正式源码差异 0，JAR 哈希匹配 |
| 2 | ZIP 是否包含完整现代产品 | **否**：不含 25 数据集/智能库存/统一现代工作台 |
| 3 | 是否包含完整经典产品 | **是（候选级）**：家庭财务 + 商贸经营 + 报表 + 数据安全 |
| 4 | 是否存在旧 ZIP 哈希冒充新源码 | **否**：旧候选已归档，新哈希与构建日志对应 |
| 5 | 是否可安全接入真实账本 | **否**：D 未授权，本轮未访问 |
| 6 | 是否可启动 | **是**：ZIP 载荷冒烟 exit 0、窗口显示、干净关闭 |

**候选状态：`RELEASE_CANDIDATE_PARTIAL`** —— 真实、可启动、可复现；但产品范围与审批仍受限。
