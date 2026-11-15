# G0V2-15 多 Windows 用户与真实 DPI 验收计划

- 日期：2026-11-15；状态：**PLAN_READY / EXECUTION_BLOCKED**（当前环境无第二 Windows 用户）
- 依据：`GATE0_SECURITY_ACCEPTANCE_STANDARD_V2.md` §4.4：G0V2-15 为正式准入前置，
  需在独立 Windows 用户/真实 DPI 环境完成；**不得用两个应用实例冒充两个用户**。

## 1. 环境要求

| 项 | 要求 |
|---|---|
| 主机 | Windows 10/11 x64，普通用户可登录（无需改安全策略） |
| 用户 | 两个标准本地账户 A、B（可 `net user` 创建，执行者需管理员仅用于建号/复核；应用运行不要求管理员） |
| 应用 | 便携 ZIP（最新候选，sourceCommit `1291d45…`，zip `0e1e994a…`）解压到两处独立目录或同一目录两份 |
| 数据 | 每用户默认 `%LOCALAPPDATA%\Billing`；A/B 自然隔离 |
| 工具 | `icacls`、`takeown`（仅读查）、可选 Process Explorer 手工复核 |

## 2. 多用户隔离测试矩阵

| # | 步骤 | 预期 | 判定点 |
|---|---|---|---|
| M1 | A 登录，运行 `BillingCli stats`（seed-demo 建 145 账单） | A 数据目录生成 billing.db/-wal/-shm | 文件仅 A 可写 |
| M2 | `icacls` 输出核对 A 数据目录 ACL | 仅 A + SYSTEM/Administrators；无 Users 泛权 | ACL 断言（脚本自动） |
| M3 | 切换到 B，运行 `BillingCli stats` | B 看到空账本（0 账单），新建独立数据目录 | B 数据目录 ≠ A；B 看不到 A 的账单 |
| M4 | B 尝试读取 A 的 `billing.db`（直接文件读） | **拒绝**（AccessDenied） | 跨用户文件级隔离 |
| M5 | B 以 B 身份恢复 A 的备份文件（复制到 B 备份目录后 restore） | 按 B 自身账本语义执行；A 文件未被修改（哈希不变） | 源文件只读保护 |
| M6 | A/B 同时启动 GUI | 两进程各自数据目录，互不共享连接 | 并行启动隔离 |
| M7 | A 备份 → A 恢复 → A 重启 | 数据一致；B 全程不受影响（B db 哈希不变） | 修改隔离 |
| M8 | 用户注销并重新登录 | 数据持久、无需重新初始化 | 会话生命周期 |
| M9 | 跨用户检查临时目录/日志/导出/配置 | 全部位于各自 `%LOCALAPPDATA%\Billing` 下 | 无全局共享写点 |

自动化：`tools/security/Test-WindowsMultiUserIsolation.ps1 -UserA <名> -UserB <名>`
产出 `MULTIUSER_ISOLATION_REPORT.txt`（每个 M 项 PASS/FAIL + 证据摘要）。
**脚本未在双用户环境执行过 = EXECUTION_BLOCKED，不得标记 PASS。**

## 3. DPI / 显示适配测试矩阵

| # | 场景 | 预期 |
|---|---|---|
| D1 | 系统缩放 100/125/150%（登录界面与主窗口） | 无裁切/溢出；控件可点击 |
| D2 | **运行中动态改缩放**（注销或 Display 设置切换后重开） | 重开后布局正确；不依赖启动时单次读取 |
| D3 | 多显示器：窗口拖到副屏（不同缩放） | 内容跟随 DPI 变化，无模糊/错位 |
| D4 | 字体缩放（辅助功能 更大文本） | 表格/对话框可读，按钮不遮挡 |
| D5 | 深/浅主题 × 各分辨率（已有 r5-visual 矩阵继承） | 与既有视觉矩阵一致 |

已继承：自动化截图矩阵（dark/light × 5 分辨率 × DPI100/125/150，r5-visual-*，
当前 HEAD 证据）。**未验证**：真实系统级 DPI 切换/多显示器（需实机，EXECUTION_BLOCKED）。

## 4. 验收标准

- M1–M9 全部 PASS（脚本 + 人工复核），且 A/B 任一方数据文件哈希在对方操作前后不变；
- D1–D5 在至少一个非 100% 缩放的真实会话中人工复核通过；
- 全部证据归档到 `evidence/g0v2-15/`，随后重跑证据账本封印；
- 任一项失败 → 记录根因，修复后重测，不得降级标准。

## 5. 外部阻塞说明（V3.4.1 复核）

- 当前开发环境为单用户交互会话。`Get-LocalUser` 只读核查显示另有两个**启用**的本地账户
  `CodexSandboxOffline` / `CodexSandboxOnline`（沙箱服务账户，非业务验收用户，且无交互凭据）；
  本机无其他可登录个人账户。按用户边界**不得创建系统账户、不得提权**，也不能用沙箱账户
  或两个应用实例冒充"两个独立用户"。
- 本计划与脚本已就绪；2026-11-15 23:03 使用重建候选
  （`sha256=93f6d784…`）在沙箱 `%LOCALAPPDATA%` 下重跑 `-Phase Seed`：`seed.result=PASS`、
  `seed.broadAclEntries=0`，仅证明脚本与 ACL 基线在当前候选上可用，**不是**多用户验收。
- 真实执行需用户指派测试机或提供双用户环境（并完成 D1–D5 实机 DPI 复核）后按 §2/§3 执行。
- 在完成前 G0V2-15 保持 **NOT_VERIFIED / EXECUTION_BLOCKED**，不得充当发行证据。
