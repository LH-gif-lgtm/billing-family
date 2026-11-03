# Billing —— 家庭记账（完全离线）

一个只在你这台电脑上运行的家庭记账软件：**不联网、不上传、不需要在线账号**。
数据是一个文件，你可以随时拷走。

> **产品边界（2026-10-17 起生效）**：Billing V2.0 仅支持 PC 桌面端本地离线使用。
> 不开发手机/平板端、手机浏览器页面、局域网共享服务、远程设备授权、多设备同步或网络访问 API。
> 家庭成员仍可在同一台电脑上使用各自的本地身份和权限。

---

## 我想……（请对号入座）

| 我想做的事 | 怎么做 |
| --- | --- |
| **打开程序开始记账** | 双击发布包根目录的 **`Billing.exe`**。它自带运行时，不需要 JDK；当前候选见 `docs/release-readiness/FINAL_RELEASE_MANIFEST.md` |
| **开发时启动当前源码** | 双击 `启动Billing.bat` 或 `打开记账.bat`：两者都是开发启动器，需要 JDK 21 + Maven，会先构建当前源码，**不是发布版启动器** |
| **换一台电脑用** | 把整个 `Billing` 文件夹拷过去，双击 `Billing.exe`。带上旧账本就把 `data\billing.db` 一起拷 |
| **看怎么用（记账、备份、导入导出、权限）** | 打开 **[docs/Billing_2.1.0_User_Manual.md](docs/Billing_2.1.0_User_Manual.md)** |
| **想先看看用起来什么样** | 账本里可放合成演示数据；正式账本不要混入演示数据 |
| **改代码 / 重新打包** | 运行 `tools\package\package.bat`（会重建 `dist\Billing`，执行前先备份账本） |
| **跑一遍测试确认没坏** | 在项目根目录运行 `mvn -B clean verify` |
| **看项目现在什么状态** | [docs/PROJECT_STATUS.md](docs/PROJECT_STATUS.md) |

> 如果你不打算改代码，**只需要 `dist\Billing\` 这一个文件夹**——它自带运行时，
> 目标电脑不需要装 JDK、不需要联网。

---

## 这是什么

一个给家庭用的记账工具。设计上的几条硬规矩：

- **完全离线**：程序里不存在任何网络代码（构建期由架构测试强制，不是"我们没写"）；
- **钱只能通过流水变动**：账户余额永远由账单推导出来，程序里没有"直接改余额"的入口——
  改余额的唯一办法是记一笔「余额调整」，它会作为一笔账留痕；
- **发生过的事不许删**：账单只能作废（保留原值 + 原因 + 时间），账户/分类/成员有引用就只能停用；
- **算账的口径只有一处**：转账和余额调整永不计入收支统计，因此总览、报表、预算三处的数字必然一致；
- **危险动作先备份**：批量操作、导入、恢复之前自动快照；恢复失败会自动回到操作前的状态。

想了解这些规矩是怎么落到代码里的，看 [docs/SAFETY_TRACE.md](docs/SAFETY_TRACE.md)
（把 48 条防呆规则和 32 个异常场景逐条对应到具体测试）。

---

## 功能一览

| 模块 | 能做什么 |
| --- | --- |
| 总览 | 本月收入/支出/结余、总资产、待确认账单、预算提醒 + 4 张图 + 最近账单 |
| 记一笔 | 支出/收入/转账；防重复提交、疑似重复提示、异常金额与日期确认、余额转负提示 |
| 账单 | 七项筛选、排序、分页、批量作废、详情含修改轨迹、双击编辑 |
| 账户 | 现金/银行卡/微信/支付宝等；可见余额与隐私说明；余额调整 |
| 分类 | 两级分类树；停用不影响历史统计；系统分类受保护 |
| 家庭成员 | 默认成员、成员收支与占比 |
| 预算 | 月度/年度 × 总预算/分类预算；80%/100%/120% 三档提醒 |
| 固定账单 | 房租/宽带等周期性账单：到期生成**待确认草稿**，确认后才入账 |
| 财务分析 | 月度 / 分类 / 趋势 / 年度 / 账户 五个页签 |
| 数据导入 | Excel（.xlsx/.xls）与 CSV 五步向导：预览后再写入，可整批撤销 |
| 数据安全 | 备份（手动/每日自动）、恢复（失败自动回滚）、体检、清理策略 |
| 设置 | 主题（浅/深）、字号缩放、备份策略、操作日志、关于 |

---

## 技术信息（给要改代码的人）

| 项 | 值 |
| --- | --- |
| 技术栈 | Java 21 + JavaFX 21 + Maven + SQLite（JDBC）；无 Spring、无 Web、无浏览器 |
| 分层 | JavaFX UI → Controller → Service → Repository → SQLite（架构测试强制分层） |
| 金额 | 数据库存整数**分**，Java 用 `BigDecimal`/`Money`；源码级禁止浮点金额 |
| 数据库 | Schema V2：20 表 / 34 索引 / 8 触发器 / 2 视图（V1 冻结脚本未改，V2 增量迁移） |
| 测试 | **937 项**（`mvn -B clean verify`）；10 万笔报表性能专项需显式 `-Dperf.groups=perf -Dperf.excluded.groups=` |
| 代码规模 | main 约 41,700 行 / test 约 30,800 行；文档以 `docs/` 当前索引为准 |
| 打包 | `tools\package\package.bat`（jpackage `app-image`，免 WiX）；运行时依赖复制已限定 `includeScope=runtime` |

### 目录结构

```
billing\
├── 打开记账.bat          开发启动器（需要 JDK 21 + Maven；不是发布版启动器）
├── 启动Billing.bat       同上（内容相同，别名）
├── pom.xml               构建定义
├── src\main\java\        源码（按 ui / service / repository / domain / db 分层）
├── src\test\java\        测试
├── docs\                 设计、数据库、业务规则、使用手册、验收与状态文档
├── tools\package\        打包脚本
├── tools\launch\         开发启动脚本
├── dist\Billing\         旧 Phase 4 发布包（便携目录，双击 Billing.exe 即用）
├── data\ backup\ export\ logs\ config\    运行时目录（本项目自己的测试账本与日志）
└── target\               构建中间产物
```

### 文档导航

| 文档 | 什么时候看 |
| --- | --- |
| [使用说明](docs/使用说明.md) | **使用软件时看这个**（面向用户，含界面截图） |
| [操作手册](docs/操作手册.md) | V1 时期的旧手册，已过时，只作历史记录 |
| [PROJECT_STATUS](docs/PROJECT_STATUS.md) | 现在做到哪了、每个阶段的结果 |
| [V2 五阶段路线](docs/V2_FIVE_PHASE_ROADMAP.md) | 当前有效的 V2.0 开发阶段、门禁与范围 |
| [PC 单机版范围调整报告](docs/V2_PC_STANDALONE_SCOPE_ADJUSTMENT.md) | 取消局域网多端共享后的仓库审计与处理结论 |
| [DESIGN](docs/DESIGN.md) | 架构与技术决策（为什么这么写） |
| [DATABASE_DESIGN](docs/DATABASE_DESIGN.md) | 表结构与约束 |
| [BUSINESS_RULES](docs/BUSINESS_RULES.md) | 业务规则编号表（BR-xxx） |
| [SAFETY_RULES](docs/SAFETY_RULES.md) | 防呆规则（G-xx）与异常场景（E-xx） |
| [SAFETY_TRACE](docs/SAFETY_TRACE.md) | 每条防呆规则的落地位置与验证方式 |
| [TEST_PLAN](docs/TEST_PLAN.md) | 怎么测的 |
| [ACCEPTANCE_CRITERIA](docs/ACCEPTANCE_CRITERIA.md) | v1.0 验收判据（含逐条证据与未勾项） |
| [WALKTHROUGH](docs/WALKTHROUGH.md) | 需要人眼确认的界面清单 |
| [PACKAGING](docs/PACKAGING.md) | 打包与发布验收记录 |
| [CHANGELOG](docs/CHANGELOG.md) | 每个阶段做了什么、修了哪些缺陷 |
| [V1_FROZEN_SPEC](docs/V1_FROZEN_SPEC.md) | 冻结规格（不可擅自改的部分） |
| [V2_UPGRADE_REPORT](docs/V2_UPGRADE_REPORT.md) | V2.0 改了什么、没改什么（12 项逐条交代） |
| [BUG_REPORT](docs/BUG_REPORT.md) | 一次完整缺陷排查的逐条处理（含未修项与理由） |
| [V2_UI_DESIGN](docs/V2_UI_DESIGN.md) | V2 设计系统：颜色 / 排版 / 间距 / 按钮 / 图标 |
| [TODO](docs/TODO.md) | 待办与技术债 |

---

## 需要知道的三件事

1. **数据在哪**：默认在 `dist\Billing\data\billing.db`（开发时是 `<项目>\data\`）。
   如果程序目录不可写，程序会**明确弹窗**告诉你它换到了 `%LOCALAPPDATA%\Billing\data`——
   状态栏也会长期显示真实位置。
2. **备份很重要**：每天首次启动会自动备份一份（保留最近 30 份），手工备份永久保留。
   「数据安全」页可以随时看、清理、恢复。**整个 `data\billing.db` 拷走就是完整备份。**
3. **界面走查还没做完**：自动化测了 483 项，但有 11 项（观感、手感、断网、1 小时连续使用）需要人眼看，
   清单在 [WALKTHROUGH.md](docs/WALKTHROUGH.md) §2，大约 10 分钟。
