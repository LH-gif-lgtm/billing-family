# V4.7 + V4.8 检查点（2026-11-17，优先阅读）

- HEAD `157fe80`（V4.7 提交；V4.8 提交紧随其后）；分支 `feature/trade-fusion-p4-r1-closure`；
  受保护 3 文件仍仅本地修改；Hook `3d0098ac…` 未变。
- V4.7：智能库存完整化 —— 纯 JDK 引擎九件套（数据质量/参数治理/安全库存/补货/预测/异常/健康/调拨/追溯，
  DecisionEnginesTest 37 项）+ 正式事实构建器/决策中心服务（A–H 10 项 + 采纳草稿 + 追溯）+
  决策中心 GUI（真实 Stage 2 项）；临时参数状态保持。
- V4.8：统一产品壳 `UnifiedProductShell`（隔离候选 ISOLATED_INTEGRATION_CANDIDATE）——
  单 Stage/单身份会话/正式服务/隔离 SQLite；导航：首页（驾驶舱摘要+正式 dashboard）/商贸经营/财务分析/
  25 数据集/智能库存中心/数据安全/家庭中心；跨模块一致性+关闭重启持久化+运行期撤权（壳 3 测试）。
  正式载荷零改动；bootstrap 重开幂等（开发凭据重置/操作员复用/种子跳过）。
- 测试：全 reactor **322/0/0/0**（UI 2/引擎 48/集成 186/formal-isolated 38/原型 48，`build/v48-reactor.log`）。
- 证据链：**4585 项，head `204eb39b…` verify PASS**（`evidence/v47v48/` 新增）。
  正式模块主源码零变更 → 1297+ 历史证据沿用（未重跑）。
- 文档：`V47_INTELLIGENT_INVENTORY_AUDIT/ACCEPTANCE.md`；`V48_UNIFIED_ARCHITECTURE_ACCEPTANCE.md`、
  `V48_SESSION_PERMISSION_MATRIX.md`、`V48_CROSS_MODULE_CONSISTENCY.md`、`V48_WORKSPACE_UI_ACCEPTANCE.md`、
  `V48_GUI_BUSINESS_E2E.md`、`V48_ISOLATED_PRODUCT_CANDIDATE.md`、`V48_FINAL_GAP_REGISTER.md`。
- 状态：B1=PENDING_USER_DECISION / FORMAL_ACCESS=DISABLED / GATE0=NOT_APPROVED /
  FINAL_RELEASE=PENDING_USER_APPROVAL / Q9 未决 —— 本轮零变更。
- 下一步（V4.9 可自主项）：候选事件刷新（不建新总线）/深色主题接入 ThemeManager/长时运行；
  G48-03 需用户决定受保护文件；G48-06/07 需审批；G48-05 需环境。

---

# V4.6 检查点（2026-11-17，优先阅读）

- HEAD `d661c66`（V4.6 代码+验收文档提交）；分支 `feature/trade-fusion-p4-r1-closure`；
  受保护文件仍仅 3 个 R6/R7 修改；Hook `3d0098ac…`。
- V4.6 成果：多字段排序（SortSpec/ASC-DESC/NULLS_FIRST-LAST/同值稳定=引擎序/旧单字段保存迁移/
  未知与重复拒绝；不下推 SQL，无注入面）；设计器多级排序 UI（加/删/优先级/方向/空值/恢复默认/方案还原）；
  修复 2 处真实 UI 缺陷（setAll 清空选择值、重复字段渲染崩溃）；六空数据集经真实业务夹具
  （收付款/核销/未分配/退货质检/两仓调拨/预测回测）升级 VERIFIED 并逐集执行
  搜索→组合条件→排序→分页→汇总→导出管线；1005 行采购订单 21 页跨页无重复无遗漏；
  导出值级=正式仓储、隐藏列不泄露、CSV 公式中和按契约。
- 测试：全 reactor **270/0/0/0**（UI 2/共享 11/集成 186/formal-isolated 23/原型 48）；
  新增 ReportMultiSortTest 15、FormalIsolatedDatasetQualityTest 7、GUI Stage E2E 1。
- 门禁：d661c66 BSG_OK（staged=8 java=5 sqlSinks=0 r7Exceptions=0 semgrep=0）；
  Mimosa scanner_enobufs 兼容提示=已知 G0-1 阻断，非新结论。
- 证据链：3860 项，head `e4921a12…` verify PASS（`evidence/v46/` 新增 4 件）。
- 状态：B1=PENDING_USER_DECISION / FORMAL_ACCESS=DISABLED / GATE0=NOT_APPROVED /
  FINAL_RELEASE=PENDING_USER_APPROVAL —— 本轮零变更。
- 下一步：方案跨重启持久化（PARTIAL）；V4.8 正式载荷接线待 B1/C 审批；Q1–Q10 用户决策；
  2026-11-23 CVE 周触发复核。

---

# V4.0 检查点（2026-11-16，优先阅读）

- HEAD `f40f8c6`（V4 收口文档提交前）；分支 `feature/trade-fusion-p4-r1-closure`；
  受保护文件仍仅 3 个；Hook `3d0098ac…`。
- V4 成果：报表正确性（29 测试）；25 数据集隔离适配（19 正式 + 6 保守参数，`billing-formal-isolated`）；
  现代数据集浏览器/统一隔离入口（真实 Stage 25 集、正式写入→刷新）；Temurin 21.0.13+9 运行时；
  ZIP `699ff510…` 201 项、双部署 `PORTABLE_DEPLOYMENT_VERIFIED`；CVE 计划触发 2026-11-16 19:49 result=0。
- 测试：p5 204/0/0/0；报表 29；候选验收 PASS；许可证仅素材 REVIEW。
- 待办：Q1–Q10 用户决定（`V4_FINAL_USER_DECISIONS.md`）；2026-11-23 CVE 周触发复核；
  正式产品 UI/C 阶段未授权；多用户/DPI BLOCKED。
- 状态：B1=PENDING_USER_DECISION / FORMAL_ACCESS=DISABLED / GATE0=NOT_APPROVED / FINAL_RELEASE=PENDING_USER_APPROVAL。
- 构建前置：`mvn -o -Dmaven.test.skip=true install`（根构件）后 p5 构建；Temurin 路径
  `build/temurin/temurin-21/jdk-21.0.13+9`（`JAVA_HOME`）。

---

# V3.4.1 检查点（2026-11-15，优先阅读）

## 现场

- 分支 `feature/trade-fusion-p4-r1-closure`；本轮提交：
  `9c4f6f5`（G0V2-14）、`9d149d2`+`f8bdec3`（G0V2-18）、`a929d60`（G0V2-20）、
  `c71e205`（G0V2-13）、`0839a17`（G0V2-15）、`af6d3cd`（缺口登记/业务复核/封印）。
- 工作区仅 3 个受保护文件修改（`TradeGuiE2ETest.java`、`native-save-picker.ps1`、
  `R6CallGraph.java`），未覆盖、未还原。
- Hook `3d0098ac…` 未变；证据链 `EVIDENCE_LEDGER.jsonl` **1712 项**
  head `06a2efdd…`（verify PASS；终封后以矩阵/报告最新数字为准）。
- 安全状态：`B1=PENDING_USER_DECISION` / `FORMAL_ACCESS=DISABLED` / `GATE0=NOT_APPROVED`。

## 本轮成果（可复核）

- G0V2-14：R7 语义层扩展（sanitizer/format-join/builder 变更史/split-List.of 派生/别名逃逸防护）
  + Semgrep OSS taint 第二意见层 + 门禁同线互证 + 哈希绑定例外登记；40 sink 用例、全库 625 文件、
  911 sink；门禁控制 22/22。见 `G0V2-14_TAINT_COVERAGE_REPORT.md`。
- G0V2-18：`LicenseAudit.mjs`（32/32 许可 OK、0 禁止）；`THIRD_PARTY_NOTICES.md` 随 ZIP；
  候选重建 187 项、两次构建同哈希 `93f6d784…`、双部署 `PORTABLE_DEPLOYMENT_VERIFIED`；
  运行时 Oracle JDK 与素材来源转 Q6/Q7。见 `LICENSE_COMPLIANCE_AUDIT.md`。
- G0V2-20：3 条历史 open 逐项定性（1 修复+注入回归 29/0/0/0；2 测试非安全用途 2/0/0/0）；
  `mimosa validate` 仍拒绝升级，ledger 保留 open，G0-1 BLOCKED。
- G0V2-13：`CveExceptionGate.mjs` 例外门禁（10/10 控制 + 包装器 clean/vuln/approved）；
  真实复扫 25 包 0 known；周期触发待 2026-11-16 09:00。
- G0V2-15：环境只读核查（无可用个人第二账户；不得建号/提权）；沙箱 Seed 在重建候选上 PASS；
  实机多用户/DPI 仍 EXECUTION_BLOCKED。
- 业务：trade 7 套件 24/0/0/0；p5 全模块 151/0/0/0（金向量 + D5 25 数据集）；主源码自 `1291d45` 零变化。
- 全域缺口：`GATE0_FINAL_GAP_REGISTER.md`（A–F 分类，工程与审批分离）。

## 下一步（可直接执行）

1. **等待/收集用户 Q1–Q8 决策**（`GATE0_B1_APPROVAL_REQUEST_V3.md` §9）；不得自行批准。
2. 2026-11-16 09:00 后检查 `evidence/cve-governance/` 新增目录，将 CONFIGURED_NOT_YET_OBSERVED
   升级为 observed（并复核链式封印）。
3. 若用户批准 Q6=a：下载 Temurin 21（GPLv2+CE）→ 重建 app-image/ZIP → 重跑便携双部署与许可证审计；
   若 Q6=b：归档 Oracle 条款与个人使用声明。
4. 若用户批准 Q4=a：将 `R7-EXC-001` 改为 APPROVED（含到期日）并按流程登记；
   若拒绝：按生成式常量/替代方案重构 Migrator（需新迁移架构评审）。
5. 不得：接真实账本/MDB、启用正式 Service、修改 Schema V17、执行正式财务写入、降低门禁规则。

## 常用命令

```bash
node tools/security/Test-G0V2-14Taint.mjs
node tools/security/Test-BillingSecurityGate.mjs
node tools/security/Test-CveExceptionGate.mjs
node tools/security/LicenseAudit.mjs
node tools/security/Seal-EvidenceLedger.mjs --verify --ledger docs/trade-fusion/final-delivery/evidence/EVIDENCE_LEDGER.jsonl
```

---

# 恢复指南（最新）

> 先读：`BILLING_ZCODE_FINAL_EXECUTION_V6.md` 与根目录 `AGENTS.md`。

# 恢复指南（最新）

# 恢复指南

## 新会话第一步

```bash
git rev-parse HEAD
git status --short
cd C:/Users/L.L/Desktop/billing
mvn -o -B -f p5-modern/pom.xml verify
```

确认 HEAD 与工作区（应仅 3 个 R6/R7 遗留修改）。

## 下一任务选择

R12-02b 已完成（0aa7739），R12-01 整体完成（a–e，最新提交）。下一步 R12-03 财务口径事实审计与金标准，然后 R12-04 授权读负例。
1. 新建 `p5-modern/billing-inventory-intelligence`（纯 JDK，无 JavaFX/DB）。
2. 从 `p5-prototype` 的 DecisionMath/DecisionForecast/DecisionEngine 提取纯函数与结果模型（保留原型行为）。
3. 让原型与 R11 适配器共同依赖该模块；R11 删除 `ContractDecision` 简化口径。
4. 金标准 + 跨模块同输入同输出测试；旧结果对比。
若选择 R12-01：先实现 17 个 DEFINITION_ONLY 数据集的 loader，复用 ReportEngine 语义（过滤/分组/分页），逐项 14 点验收。

## 注意

- 不接正式数据；不改 Schema V17；不开 DS/提权；不 push。
- 每批次：测试→证据→门禁→本地提交→更新本目录任务表。


## 2026-11-13 持续执行检查点

- HEAD：`176a544`（本文件与 AGENTS.md 将随下一提交更新）。
- 工作区：仅 3 个 R6/R7 遗留修改 + 1 个证据 PNG 差异；用户未跟踪目录保持。
- 本轮成果：正式备份/恢复 65 项（0 fail / 2 skip 符号链接）；现代 reactor 79+48 全过。
- 已验证：R12-01～R14-04、R15-01；Gate 0 BLOCKED；D-08～D-11 POLICY_PENDING。
- 下一项可直接执行：R12-06 迁移预演 GUI（合成源、隔离；不改真实 MDB）。
- 外部阻塞：G0-2 符号链接（管理员）、R12-07b MSI（WiX）、R12-06b 真实 MDB（授权副本）。
- 永久边界见根目录 `AGENTS.md`。


## 2026-11-13 V6 检查点

- 实际 HEAD：`90623c1`（本批文档提交前）；工作区：3 个 R6/R7 修改 + 1 个证据 PNG 差异。
- 已保存 V6 总指令与 AGENTS 入口；主控台账已同步至 R15-01 完成、R15-02 阻塞。
- 最近实测：正式 1297/0/0/21；现代 reactor 79+48+11+2 全过；备份域 65/0/0/2。
- 下一可直接执行：R12-06a 迁移预演 GUI（LegacyMigration 合成源 + Stage）。
- 外部阻塞：G0-2 符号链接（管理员）、MSI（WiX）、真实 MDB（授权副本）、D-08～D-11。


## 2026-11-13 续跑检查点

- HEAD：`43e6a2a`；工作区：3 个 R6/R7 修改 + 1 个证据 PNG 差异。
- 新增：R12-06c 迁移预演 GUI（合成校验/8 类隔离/试迁/回滚/对账），Stage 1 项，截图 2 张。
- 本轮实测：现代 reactor 集成 80 / 原型 48 全过；正式全量上一真实结果 1297/0/0/21。
- 下一可直接执行：RC 合成业务数据持久化预演（沙箱 ACL + 正式 UI 写入→重启→读取）；随后 G0-2 管理员复验、WiX 安装器、授权 MDB。
- 停止原因：ENVIRONMENT_INTERRUPTED（上下文限制）；产品状态 INCOMPLETE。


## 2026-11-13 最新检查点

- HEAD：`e2a9bd1`；工作区：3 个 R6/R7 修改 + 1 个证据 PNG 差异。
- 新增 R12-07c：RC 合成业务持久化——seed 145 账单/4 账户/3 成员 → GUI 启动
  “家庭成员登录” → 关闭 → 重启后统计一致，自动备份 1 条，quick_check 通过。
- 下一项可执行：R12-06b 只读 MDB 解析 SPI + 合成夹具（不读真实 MDB）；
  或安装生命周期脚本（WiX 缺失前只能准备，不能验收）。
- 外部阻塞未变：G0-2（管理员）、WiX、授权 MDB、D-08～D-11。
- 停止原因：ENVIRONMENT_INTERRUPTED；产品状态 INCOMPLETE。


## 2026-11-13 R12-06b 检查点

- HEAD：提交本检查点后以 `git log -1` 为准；此前 `0075f5c`。工作区：3 个 R6/R7 修改 +
  1 个证据 PNG 差异；用户未跟踪文件保持。
- 新增：`migration/mdb/` 只读 SPI（`LegacyMdbReader`、`ReadOnlyMdbFiles`、`UnavailableMdbReader`、
  `FixtureMdbReader`、`SyntheticMdbFixture`、`MdbMappingProfile`、`LegacyMdbMapper`）；
  预演 GUI 源改为“映射夹具 → 业务校验”，仍显示 8 类隔离。
- 验证：`mvn -o -B -f p5-modern/pom.xml -pl billing-integration test` → 88/0/0/0；
  其中 `LegacyMdbReaderTest` 8 项：探测/结构/只读通道拒写/失败关闭/确定性/映射/缺表缺列。
- 未证明：真实 MDB/ACCDB 解码（`UnavailableMdbReader` 明确失败关闭，`REAL_MDB_DECODER_UNAVAILABLE`）；
  真实字段名、GBK 编码、精度与主外键关联均 NOT_VERIFIED。
- 下一项可执行：安装生命周期脚本准备（WiX 缺失只准备不验收）；或 D-08～D-11 政策选项与数字示例；
  或 RC 候选与源码一致性核对。真实 MDB 解码需获准隔离副本后方可继续。
- 外部阻塞未变：G0-2（管理员）、WiX、授权 MDB、D-08～D-11。


## 2026-11-13 R12-07d/e 检查点

- HEAD：本检查点提交后以 `git log -1` 为准；此前 `2979b79`。
- 新增脚本：
  - `tools/release/Verify-RcProvenance.ps1`：候选 ↔ 源码一致性、启动类、运行时、依赖、SHA256SUMS。
  - `tools/release/Build-RcInstaller.ps1`：WiX 检测；缺失时写 `installerStatus=BLOCKED` 并退出 2，不装全局工具。
  - `tools/release/Test-RcAppImageLifecycle.ps1`：隔离复制安装 → seed 145 账单 → GUI → 卸载程序保留数据 →
    重装 → 统计/哈希一致。
- 证据：`R12_RC_PROVENANCE_REPORT.md`、`R12_INSTALL_LIFECYCLE_REPORT.md`、
  `evidence/r12-rc/RC_PROVENANCE.txt`、`evidence/r12-install/`。
- 状态：`RC_PROVENANCE_VERIFIED`、`APP_IMAGE_LIFECYCLE_TESTED`；`INSTALLER_BUILT` /
  `INSTALL_LIFECYCLE_VERIFIED` 仍 NOT_VERIFIED（无 WiX），多 Windows 用户 NOT_VERIFIED。
- 下一项可执行：D-08～D-11 政策选项与数字示例（需用户/会计最终批准）；或正式报表/智能库存
  未覆盖验收项梳理；或 RC 重建脚本改进（保留既有 sandbox 证据）。真实 MDB、MSI、G0-2 仍阻塞。


## 2026-11-13 R12-06d 检查点

- HEAD：`0f0c3bb` 之后新增迁移预演文件选择；提交后以 `git log -1` 为准。
- 新增：`MigrationPreviewPane.load(Path)` + “选择旧库文件…”按钮；合成夹具只读载入并仍产生
  8 类隔离；真实 MDB/ACCDB 只做文件头探测并拒绝，界面显示 `NOT_VERIFIED`，不读取业务数据。
- 验证：集成 89/0/0/0；`MigrationPreviewTest` 2 项（工作台流程 + 文件选择/拒绝真实库）。
- 未证明：真实旧库解码、字段/编码兼容仍 NOT_VERIFIED；文件选择对话框未做自动化点击。


## 2026-11-13 R12-07f 检查点

- 已用 `Build-RcCandidate.ps1 -SkipTests` 重建 `build/r12-rc`（sourceCommit `7ba77b8`，
  MANIFEST 记录 `inputJarSha256=f97d886b…5d51`）。
- 已跑通：来源核对（219 哈希 0 失败）、持久化（145 账单 seed→GUI→重启→check）、
  运行时两次 GUI、app-image 安装/卸载/重装数据保留；证据在 `evidence/r12-rc/` 与
  `evidence/r12-install/`。
- 新增 `tools/release/Test-RcPersistence.ps1`；`Verify-RcRuntime.ps1` 增加窗口标题等待。
- 当前候选状态：APP_IMAGE_BUILT + APP_IMAGE_RUNTIME_VERIFIED（app-image）；
  `INSTALLER_BUILT` / `INSTALL_LIFECYCLE_VERIFIED` 仍 NOT_VERIFIED（无 WiX）。
- 下一项可执行：D-08～D-11 政策选项与数字示例；或更新验收矩阵/覆盖清单。
  真实 MDB、MSI、G0-2、正式 Service 集成仍受外部条件或 Gate 0 限制。


## 2026-11-13 R12-03b 检查点

- 新增 `R12_POLICY_DECISION_PACK.md`：D-08～D-11 各 2–3 个选项、推荐值、数字示例、
  跨期/退货影响、批准方式；`FinancePolicyScenarioTest` 4 项通过（FORMULA_TESTED）。
- 政策仍 `NEEDS_POLICY_DECISION`，不得作为正式默认；`FinanceMetrics` 未改生产口径。
- 下一步可执行：验收矩阵/覆盖清单更新；或报表/智能库存未覆盖项梳理。
- 外部阻塞未变：Gate 0、真实 MDB、WiX/MSI、G0-2、D-08～D-11 批准。


## 2026-11-13 验收校正检查点

- 已按当前事实重写 `FINAL_PROJECT_ACCEPTANCE.md`（14 条逐项状态）、
  `MASTER_ACCEPTANCE_MATRIX.md`、`MASTER_EXECUTION_PLAN.md`；旧“R12 起步/8 数据集”描述已移除。
- 现代 reactor 实测：154/0/0/0（UI Kit 2 / 共享 11 / 集成 93 / 原型 48）。
- 当前候选：`build/r12-rc`，sourceCommit `7ba77b8`；正式源码自 1297 全量后未变。
- 可自主剩余：用户文档/恢复手册、覆盖补强、验收证据索引；主代码路径已到 Gate 0 边界。


## 2026-11-13 R12-08 检查点

- 新增 `CANDIDATE_USER_GUIDE.md`：启动、数据/备份/日志路径、备份恢复（含「恢复」确认词）、
  更新/重装/卸载、故障排查、安全边界与已知限制。
- 明确候选不是正式发行：无 MSI、真实 MDB 不可用、统一商贸入口未接正式账本、多用户未验证。
- 下一步可自主：验收证据索引/覆盖补强；外部条件满足后进入 G0-2、WiX、授权 MDB、正式集成。


## 2026-11-13 R12-04b 检查点

- `ReportGateway.run/export` 现在按数据集来源或定义声明在网关边界强制 COST：
  全部 `costSensitive` 数据集在无 COST 时 run 与 export 均 `COST_DENIED`，不依赖适配器自觉；
  非成本数据集不被误伤；管理员可正常执行。
- 验证：集成 94/0/0/0（`ReportGatewayTest` 5 项）。
- 未改变正式数据源状态：`FORMAL_UNCONFIGURED` 仍拒绝全部调用，Gate 0 未放行。


## 2026-11-13 R12-06e 检查点

- 修复迁移幂等缺陷：`Plan.checksum` 由“记录数量”改为源内容 SHA-256 指纹；
  相同数量但不同记录不会再被误判为已迁移而跳过。新增同数量不同内容用例。
- 修复回滚缺陷：失败回滚恢复之前的已提交标记，重放已成功计划不会被重复导入。
- `MdbTable` 将 null 单元格归一为空串，避免第三方读取器空值导致映射 NPE。
- 验证：集成 98/0/0/0（`ReportGatewayTest` 6 项；目录与映射一一对应）。


## 2026-11-13 R12-06f 检查点

- 新增 `JackcessMdbReader`（Jackcess 4.0.8，Apache-2.0）：真实 Jet 3/4 MDB 只读解码；
  `FileChannel READ` + `setReadOnly(true)`，拒绝符号链接；默认 `UnavailableMdbReader` 仍失败关闭。
- 依赖评审：`R12_MDB_DEPENDENCY_REVIEW.md`；覆盖 commons-lang3 3.18.0 / commons-logging 1.3.6；
  仅存在于 p5-modern 集成模块，不进入正式 app / RC 包。未运行 CVE 扫描，不得宣称无漏洞。
- 验证：`LegacyMdbReaderTest` 10 项（生成 Jet 4 库解码、只读哈希不变、默认读取器拒绝）、
  `MigrationPreviewTest` 3 项；集成 100/0/0/0。
- 预演 GUI：合成夹具仍 8 类隔离；真实 Jet 库可只读预演并标注“字段兼容未验证”；ACCDB/未知格式拒绝。
- 未证明：真实小管家库字段/编码/精度/关联兼容；真实样本迁移与持久化仍 BLOCKED。


## 2026-11-13 R12-07g 检查点

- 新增 `Test-RcBackupRestore.ps1`：候选 CLI 备份 → 损坏备份恢复被拒绝（exit 2）→
  账本 145 账单不变且 `check` 通过 → 恢复原始备份 exit 0 → 统计一致、`check` 通过。
- 证据：`R12_RC_BACKUP_RESTORE_REPORT.md`、`evidence/r12-rc/BACKUP_RESTORE_VERIFICATION.txt`。
- 状态：`CANDIDATE_BACKUP_RESTORE_TESTED`；不等同 R15-01 模块级验收，也不证明 UI 恢复/磁盘满/中断。
- 下一步可自主：继续补候选级诊断/文档；外部条件满足后进入 G0-2、WiX、真实样本迁移、正式集成。


## 2026-11-13 全量复跑检查点

- 正式：`mvn -B clean verify` → 1297 / 0 fail / 0 error / 21 skip / BUILD SUCCESS（5:48）。
- 现代：`P5_PROTOTYPE_STAGE=true mvn -o -B -f p5-modern/pom.xml verify`
  → UI Kit 2 / 共享 11 / 集成 100 / 原型 48 = 161 全过。
- 候选：`build/r12-rc` sourceCommit `7ba77b8`；在 HEAD `de4bb6a` 下复核
  `RC_PROVENANCE_VERIFIED`（正式 `src/main`/`pom.xml` 无差异，219 哈希 0 失败）。
- 未变阻塞：G0-2、WiX/MSI、真实小管家样本、D-05～D-11、正式 Service 集成。


## 2026-11-13 R12-09 检查点

- 新增 `CANDIDATE_RELEASE_NOTES.md`：版本、源码提交、jar 哈希、已复核项、已知限制、恢复入口。
- 风险登记校正：RK-01/RK-02 CLOSED，RK-07/RK-08 PARTIAL，新增 RK-09（Jackcess CVE 扫描缺失）、
  RK-10（正式 Service 接线阻塞）、RK-11（多用户/DPI 未验）。
- 依赖图标注当前完成/阻塞状态；FINAL #13 候选文档链已补齐。


## 2026-11-13 会话停止记录（EXTERNAL_BLOCKED）

- 实际 HEAD：`a44ea03`；工作区仅 3 个 R6/R7 遗留修改（`TradeGuiE2ETest.java`、
  `native-save-picker.ps1`、`R6CallGraph.java`），未提交；用户未跟踪文件保持。
- 产品状态：**INCOMPLETE**（不是 FINAL_PASS / ENGINEERING_COMPLETE / RELEASE_BLOCKED）。
- 本轮已完成：R12-06b/d/e/f（只读 SPI、合成夹具、内容幂等/回滚修复、Jackcess 真实 Jet
  只读解码、GUI 真实库预演）、R12-04b（网关 COST 与目录一致性）、R12-07d/e/f/g
  （来源核对、重建候选、持久化、运行时、安装卸载重装、备份损坏拒绝/恢复）、R12-03b
  政策选项、R12-08/R12-09 文档。
- 本轮实测：正式 `mvn -B clean verify` = 1297 / 0 fail / 0 error / 21 skip / BUILD SUCCESS（5:48）；
  现代 reactor = 161 / 0 fail / 0 error / 0 skip；候选 `RC_PROVENANCE_VERIFIED`、
  `CANDIDATE_PERSISTENCE_VERIFIED`、`APP_IMAGE_LIFECYCLE_TESTED`、
  `CANDIDATE_BACKUP_RESTORE_TESTED`。
- 停止原因：`EXTERNAL_BLOCKED`。剩余必要工作全部依赖以下外部条件：
  1. G0-2：管理员执行两条符号链接用例（当前 2 项 skip，NOT_VERIFIED）。
  2. G0-1：扫描器跨文件覆盖/补偿控制需审批；`scanner_enobufs` 仍未解除，不能宣称安全完成。
  3. WiX 3.x：未安装；未获准下载本地工具链，MSI/EXE 与升级/回滚无法构建/验收。
  4. 获准的小管家真实 MDB 隔离副本：字段/编码/精度/关联兼容与真实迁移未验证。
  5. D-05～D-11：补偿控制、真实数据、发行与四项财务政策需用户/会计批准。
  6. 第二 Windows 用户与真实 DPI 显示环境：多用户隔离/真实 DPI 未验证。
  7. Gate 0 放行后，正式 Service/Repository 接线与统一入口端到端验收。
- 解除后的下一动作：先管理员跑 G0-2 两条用例；同时批准 WiX 本地构建路径；收到获准 MDB
  副本后执行真实映射与迁移预演；政策签字后移除 `POLICY_PENDING` 默认。
- 恢复入口：本文件 + `BILLING_ZCODE_FINAL_EXECUTION_V6.md` + 根 `AGENTS.md`；
  用户说“继续”即按本检查点接续，不重新规划。


## 2026-11-13 Gate 0 人工解阻包检查点

- 实际 HEAD：`e3b3088`；新增解阻包与脚本，尚未提交（提交后以 `git log -1` 为准）。
- 新增：
  - `GATE0_UNBLOCK_PACKAGE.md`（G0-1/G0-2/WiX/MDB/D-05..D-11/多用户/集成顺序/审批清单）
  - `G02_SYMLINK_ADMIN_RUNBOOK.md`、`WIX_LOCAL_INSTALL_AND_MSI_PLAN.md`、
    `MDB_READ_ONLY_AUTHORIZATION_PACK.md`、`D05_D11_DECISION_SHEET.md`、
    `MULTIUSER_DPI_TEST_PLAN.md`、`GATE0_POST_APPROVAL_INTEGRATION_PLAN.md`
  - `tools/trade/Collect-Gate0Evidence.ps1`（只读采集）
  - `tools/trade/Invoke-G02SymlinkTests.ps1`（默认 dry-run，不自提权）
- 本次实测：
  - `mimosa doctor`：Semgrep 未安装、MCP 未注册、PyCG 未配置；`ok=false`。
  - `mimosa status`：open=3 / blocked=30 / fixed_static=90 / runtime_verified=0，evidence=partial。
  - `mimosa validate <TxnRepository finding>`：ledger partial，拒绝验证。
  - R7 文件型门禁控制组：14 SQL 控制 + 故障注入全部通过；3MB+2MB 输出完整。
  - G0-2 非管理员：2 run / 0 fail / 0 error / 2 skipped / BUILD SUCCESS；
    `SeCreateSymbolicLinkPrivilege` 不存在，`elevated=False`。
  - WiX：`candle.exe`/`light.exe`/`wix.exe` 均 NOT_FOUND；jpackage 21.0.11。
- 证据：`evidence/gate0/20261113-145815/`。
- 状态：Gate 0 仍 BLOCKED；G0-1 不得宣称 PASS；G0-2 仍 NOT_VERIFIED。
- 解阻方式：用户按 `GATE0_UNBLOCK_PACKAGE.md` 第 8 节回复审批清单；ZCode 收到后按顺序
  执行 D-06 → D-05/工具修复 → WiX/MDB/政策/环境 → D-07，并继续依赖满足的工程。


## 2026-11-13 MSI/工具链进展检查点

- 实际 HEAD：提交后以 `git log -1` 为准；此前 `30aed27`。
- WiX：本地 ZIP 已解压到 `build/tools/wix314`（3.14.1.8722，ZIP SHA-256
  `6ac824e1…43d31`），不全局安装；`Build-RcInstaller.ps1` 自动发现。
- MSI：`build/r12-installer/Billing-2.1.0.msi`，76,111,461 bytes，
  SHA-256 `e8184a02715d2eb1180cbff9069503564ad5adfe43964a9d56894abeceea3854`；
  `ProductName=Billing`、`2.1.0`、`ALLUSERS=1`、
  `INSTALLDIR=ProgramFiles64Folder\Billing`；UpgradeCode 固定
  `75453E03-80E2-4682-96C3-66652429C9B9`；未签名。
- 为什么 per-machine：per-user 默认 `%LOCALAPPDATA%\Billing` 与账本根目录冲突；
  自定义 per-user 子目录被 WiX ICE64 拒绝。安装需要管理员。
- 载荷：`Test-RcInstallerPayload.ps1 -StartGui` → `INSTALLER_PAYLOAD_VERIFIED`；
  提取的 jar 与候选一致，GUI“家庭成员登录”启动通过。
- 未完成：MSI 真实安装/升级/卸载/回滚/多用户（需管理员或独立测试用户/VM）。
- G0-1：Semgrep 1.136.0 已安装且 healthy，但 Mimosa 的 `pysemgrep.exe` 调用 exit 1；
  `security-scan --deep` 仍 partial/inconclusive、callEdges=0、2 条 medium advisory
  （R7SqlCheck 命令行→文件路径）。G0-1 仍 BLOCKED。
- 下一可执行：MSI 管理员/VM 生命周期（需用户环境）；G0-2 管理员窗口；G0-1 修复
  pysemgrep 调用/继续补偿；MDB 合成样本扩展；安装包签名（需证书）。


## 2026-11-13 R12-06h 检查点

- 迁移引擎新增重复键隔离：同一 `SKU@仓库` 多行库存 → `DUPLICATE_STOCK_KEY`；
  同一凭证号多行 → `DUPLICATE_VOUCHER_NUMBER`；只导入首条合法记录，不猜测合并。
- 验证：集成 101/0/0/0（`LegacyMigrationTest` 8 项）。
- 预演 GUI 新增“映射状态（结构）”表：对象/源表/源行/结构问题。
- G0-1：Semgrep 1.136.0 已安装，但原 `pysemgrep.exe` 启动器不可用；临时 shim 因命令注入
  风险已回退并删除，`semgrepAvailable=false`；deep scan 仍 partial/inconclusive、callEdges=0，
  G0-1 仍 BLOCKED。


## 2026-11-13 最终检查点（本轮窗口）

- HEAD：`976f241`；工作区仅 3 个 R6/R7 修改，未提交；真实账本
  `%LOCALAPPDATA%\Billing\data\billing.db` 存在，所有候选测试均使用沙箱 env，未触碰。
- G0-1 最小复现：`scan --deep` 对 2 文件 Java 样例输出 4 symbols / 3 edges
  （含 `Caller.main → Callee.value`）；sealed `security-scan` 仍 `pathAnalysis=0`。
  供应商问题单：`G0-1_MINIMAL_JAVA_CALLGRAPH_REPRO.md`；G0-1 仍 BLOCKED。
- G0-2 接收器：`Accept-G02Evidence.ps1` 已用非管理员报告验证为 `G02_REJECTED`（skipped=2）；
  管理员运行后用原始 surefire + 日志复核。
- MSI 环境预检：`Test-RcMsiEnvironment.ps1` 输出 `MSI_ENV_NOT_READY`（非管理员 + 真实账本），
  未发现可用 VM 工具（Get-VM/vmrun/VBoxManage 均无）。
- 本轮新增：正式 JavaFX 桌面 E2E 19/19（含原生保存框、调拨/盘点/报损/领料/质量/凭证/
  视觉矩阵/1 万行）；正式全量（GUI 启用）1297/0/0/2（仅符号链接 skip）；便携 ZIP
  74.7MB 及 A/B 双部署验收（A 145 账单/重启/备份恢复；B 0 账单独立）；per-machine MSI
  2.1.0/2.1.1 元数据与载荷验证；迁移映射状态、重复键与空格归一、CSV 转义/公式中和、
  空模块撤权修复；25 数据集导出覆盖。
- 测试：正式全量（GUI 启用）1297 / 0 fail / 0 error / **2 skip（仅符号链接）** / BUILD SUCCESS
  （14:13）；现代 reactor 169/0/0/0（UI Kit 2 / 共享 11 / 集成 108 / 原型 48）；
  GUI E2E 19/19；候选 `RC_PROVENANCE_VERIFIED`。
- 状态：Gate 0 **BLOCKED**，G0-2 **NOT_VERIFIED**（仅剩 2 条符号链接），
  MSI 生命周期 **NOT_VERIFIED**，G0-1 cross-file **BLOCKED**；产品 **INCOMPLETE**。
- 下一可执行（需外部条件）：管理员 G0-2；干净 VM/测试用户的 MSI 安装/升级/卸载；
  G0-1 MCP/PyCG/供应商调用图修复；获准真实 MDB 副本；D-05～D-11 批准。
- 停止原因：`EXTERNAL_BLOCKED`；无可继续的正式数据/安装/安全门禁工作。


## 2026-11-13 G0-1 链路丢失点检查点

- 实际 HEAD：以 `git log -1` 为准（本轮提交：`62bc45b` 链路定位/复现、
  `dfb9ae8` 门禁 `scanner_enobufs` 实测；本文件 HEAD 同步提交在其后）；
  工作区仍只有 3 个 R6/R7 遗留修改（`TradeGuiE2ETest.java`、
  `native-save-picker.ps1`、`R6CallGraph.java`）和用户未跟踪目录。
- 新增：`G0-1_PIPELINE_LOSS_ANALYSIS.md`、
  `evidence/gate0/g01-flow/`（8/9 文件扫描、sealed coverage/findings、
  IR enforce 对照、sink 阻断记录、Semgrep 入口记录、summary/repro 输出）、
  `tools/trade/Repro-G01-JavaFlow.ps1`。
- 定位结论：`security-scan` 与 `scan --deep` 共用 `auditProject`；封印投影
  `buildCoverage` 的 `threatModel` 来自 `project_model`、`pathAnalysis`
  来自 `business_logic_evidence`，二者只支持 TS/JS/Python；Java 的
  `callGraph.factsV1`（21 symbols/23 edges）未被消费。写入门禁使用的
  `--ir-mode enforce --chains <project>` 能对同一 sink 产出 2 条 high，
  但 `security-scan` 不运行该管线。
- 实测：`Repro-G01-JavaFlow.ps1` → `G01_PIPELINE_REPRODUCED`（exit 0）：
  deep 21 symbols/23 edges；sealed `pathAnalysis=not_applicable`/0/0/0、
  0 findings；enforce sink 2 high、PreparedStatement/白名单 0。
- Semgrep：托管 `semgrep-core.exe` 可用；`pysemgrep.exe`/`semgrep.exe`
  exit 1；`python -m semgrep` 可用；显式 core 路径复跑输出逐字节相同。
- Git 门禁 `scanner_enobufs`：门禁 `spawnSync` maxBuffer 64 MiB，全仓
  `scan . --deep --no-deps --json` 实测 362,973,435 bytes（`callGraph`
  228,924,639 bytes、100,000 边、`truncated=true`），因此结构性失败。
  `MIMOSA_CALLGRAPH_MAXEDGES=10000` 可降到 35,583,650 bytes，但仍
  `partial/truncated`；仅为需批准的补偿控制，未使用。证据：
  `evidence/gate0/g01-flow/git-gate-enobufs.*`。
- 本轮提交 62bc45b 的门禁在 ENOBUFS 兼容模式下放行并明确警告；不得把该
  提交解释为“项目安全”或 G0-1 PASS。
- 状态：G0-1 **仍 BLOCKED**（等供应商修复或补偿控制批准）；G0-2
  **NOT_VERIFIED**（仅剩管理员符号链接两条）；MSI 生命周期
  **NOT_VERIFIED**（无干净 VM）；真实 MDB **BLOCKED**；D-05～D-11
  **POLICY_PENDING**；产品 **INCOMPLETE**。
- 下一可执行（均需外部条件）：
  1. 管理员运行 G0-2 两条用例，再用
     `Accept-G02Evidence.ps1` 复核（仅 `G02_PASS` 才更新状态）。
  2. 将 `G0-1_PIPELINE_LOSS_ANALYSIS.md` 第 8 节交给 Mimosa 供应商；
     修复后重跑 `Repro-G01-JavaFlow.ps1`，要求 sealed 产出与调用图等价的
     pathAnalysis 证据，而不是 0。
  3. 干净 Windows VM/测试用户执行 `Test-RcMsiEnvironment.ps1` 至
     `MSI_ENV_READY` 后运行 `Invoke-RcMsiLifecycle.ps1 -Run`。
  4. 获准真实 MDB 隔离副本后做字段/编码/迁移预演；D-08～D-11 签字后
     移除 `POLICY_PENDING` 默认。
- 未做：未接正式敏感 Service/Repository，未改 Schema V17，未触碰真实账本/
  旧 MDB/发行物，未提权，未 push，未重写历史。


## 2026-11-13 G0-1 供应商材料 + 隔离控制 + 便携扩展检查点

- 实际 HEAD：以 `git log -1` 为准（本批之前为 `d729643`）；工作区仍只有
  3 个 R6/R7 遗留修改和用户未跟踪目录。
- 新增：
  - `MIMOSA_G0-1_SUPPLIER_DEFECT_REPORT.md`：可直接提交的最小样例、deep/
    sealed/IR enforce 正负例、Git gate ENOBUFS、预期/实际、修复边界、
    9 个供应商问题。状态“待提交”；无授权渠道，未声称已提交。
  - `G0-1_TWO_ISSUES_SEPARATION.md`：A `G0-1-A-GATE-ENOBUFS` OPEN；
    B `G0-1-B-SEALED-PATH-COVERAGE` BLOCKED；分别验收。
  - `ISOLATED_ENGINEERING_CONTROLS_REPORT.md` +
    `tools/trade/Test-IsolatedEngineeringControls.ps1` +
    `evidence/isolated-controls/20261113-181458/`：
    `ISOLATED_ENGINEERING_CONTROLS_VERIFIED`（非 G0_PASS）。
  - `PORTABLE_UPGRADE_AND_CONFIG_RECOVERY_REPORT.md` +
    扩展 `Test-RcPortableAcceptance.ps1` +
    `evidence/portable-upgrade/PORTABLE_ACCEPTANCE_EXTENDED.txt`。
- 实测：
  - 隔离控制：现代 22 / 0 skip / 0 fail；正式 42 / 0 skip / 0 fail；
    G0-2 符号链接 24 / 2 skip（仍 NOT_VERIFIED）；IR enforce sink 2 high、
    安全/白名单 0；真实账本元数据不变。
  - 便携扩展：A2 同版本替换 GUI/check/backup 通过且 145 账单保留；
    损坏实时库 exit 2、文件大小不变、无静默重建，良好副本恢复后 145；
    `data.dir` 越界 exit 5、无程序目录回退；恢复配置后 145 账单可读。
- 状态：G0-1 **BLOCKED**（A OPEN、B BLOCKED，等供应商/补偿批准）；
  G0-2 **NOT_VERIFIED**；MSI 真实升级 **NOT_VERIFIED**；真实 MDB
  **BLOCKED**；D-05～D-11 **POLICY_PENDING**；产品 **INCOMPLETE**。
- 下一可执行：继续检查 FINAL_PROJECT_ACCEPTANCE 中不依赖真实数据/管理员/
  供应商的正式用户场景；若只剩外部条件，按 EXTERNAL_BLOCKED 报告最小人工
  操作。


## 2026-11-13 G0-2 管理员 PASS 检查点

- 实际 HEAD：以 `git log -1` 为准（本检查点之前为 `b01c9f7`）；工作区仍只有
  3 个 R6/R7 遗留修改和用户未跟踪目录。
- 管理员真实执行 `tools\trade\Invoke-G02SymlinkTests.ps1 -Run`，原始结果：
  `elevated=True`、`mavenExit=0`、`Tests run: 2, Failures: 0, Errors: 0,
  Skipped: 0`、`result=G02_PASS`。助手文件同时记录
  `privilegePresent=True privilegeEnabled=False`；接收器按“`elevated=True`
  或 privilege 标记 + 原始 Surefire 2/0/0/0 + Maven BUILD SUCCESS”判定，
  不因 `privilegeEnabled=False` 否定零跳过通过。
- 接收命令：

  ```powershell
  powershell -NoProfile -ExecutionPolicy Bypass -File tools\trade\Accept-G02Evidence.ps1 `
    -SurefireXml target\surefire-reports\TEST-com.billing.backup.BackupPathMigrationReconciliationTest.xml `
    -RunLog build\g02-symlink\G02_EVIDENCE.txt `
    -MavenLog build\g02-symlink\mvn-g02.txt
  ```

  输出 `result=G02_PASS`；证据归档
  `evidence/gate0/g02-pass-20261113-1907/`（含 XML、TXT、助手摘要、Maven 日志、
  接收报告、SHA256SUMS）。
- 状态：**G0-2 PASS**；**Gate 0 仍 BLOCKED**（G0-1 A OPEN / B BLOCKED，
  D-05～D-11 未批）。G0-2 PASS 不得解释为整个 Gate 0 PASS。
- 下一可执行（均需外部条件）：
  1. G0-1：提交供应商报告或批准补偿；修复后重跑复现脚本，要求封印
     `pathAnalysis` 有与调用图等价的证据。
  2. MSI 真实 2.1.0→2.1.1 升级/回滚：干净 Windows VM/测试用户。
  3. 真实 MDB：授权隔离副本。
  4. D-05～D-11：业务签字。
- 未做：未接正式敏感 Service/Repository，未改 Schema V17，未触碰真实账本/
  旧 MDB/发行物，未提权，未 push。


## 2026-11-13 财务政策隔离实现 / MDB 范围分析 / ZIP 导出检查点

- 实际 HEAD：以 `git log -1` 为准（本批之前为 `5e1a4c1`）；工作区仍只有
  3 个 R6/R7 遗留修改和用户未跟踪目录。
- 财务政策：用户选择 **D-08=A、D-09=A、D-10=A、D-11=B（开票账龄+到期逾期
  双口径）**。新增 `ApprovedFinancePolicy.java` 与 25 项政策/3 项服务测试，状态
  `APPROVED_ISOLATED`（非 `FORMAL_APPROVED`）；正式会计待验。
  - D-08：过账期归属、原出库成本恢复、正常/待检/报损、关账/重复/关联/重大
    更正守卫；
  - D-09：净销售扣折扣/退货、税不进毛利、销售运费单列、采购运费不二次扣、
    COST 权限拒绝、经营贡献非净利润；
  - D-10：期初/期末平均、月/季/年、在途排除、零/不可靠 undefined、成本口径
    一致、日加权仅扩展位；
  - D-11：开票账龄 + 到期逾期双报表、部分收款/多次核销/贷项/退款、重复回调、
    跨年/边界/无到期日/截止日早于开票日、预览不自动坏账。
- 回归：`ApprovedFinancePolicyTest` 24/0/0/0；
  `P5_PROTOTYPE_STAGE=true mvn -o -B -f p5-modern/pom.xml verify`
  → UI Kit 2 / 共享 11 / 集成 143 / 原型 48 = 204，0 fail / 0 error / 0 skip。
- MDB 范围：`TARGET_SCOPE_AND_RELEASE_DECISIONS.md` 提供拟定变更、范围对照、
  10 个问题的直接回答、影响清单与“不删除代码”的边界。真实 MDB 仍
  **NOT_VERIFIED / OUT_OF_SCOPE_PENDING_CONFIRMATION**，待用户确认。
- 期初建账：发现 `OPENING_BALANCE_UNCONFIRMED` 缺口；新增隔离
  `OpeningBalancePlan`（6 项测试）校验现金/应收/应付/库存/权益平衡、重复/
  负数/日期与预览；**受权写库、审计、库存成本衔接仍未实现**，见
  `OPENING_BALANCE_ISOLATED_PLAN.md`。
- ZIP 便携：`Test-RcPortableAcceptance.ps1` 增加导出冒烟（144 行、BOM、表头）
  与替换/损坏库/坏配置；`PORTABLE_DEPLOYMENT_VERIFIED`。MSI 仍
  **NOT_VERIFIED**，不因便携通过而标记。
- G0-2：**PASS**（管理员 2/0/0/0；`G02_PASS`；证据
  `evidence/gate0/g02-pass-20261113-1907/`）。
- G0-1：**BLOCKED**（A OPEN / B BLOCKED）；Gate 0 仍 BLOCKED，G0-2 PASS
  不等于 Gate 0 PASS。
- 下一步可执行（按依赖）：
  1. 用户确认 MDB 范围变更；确认后更新验收 #9/用户指南，不删除代码。
  2. 若批准期初建账继续，设计受权写入/审计/冲销与成本池衔接（隔离、合成数据）。
  3. D-08～D-11 正式会计适用性验证（科目/税额/结账/披露/真实样本）。
  4. G0-1 供应商/补偿；MSI 干净 VM；真实 MDB 仅授权副本；多用户/DPI。
- 未做：未接正式敏感 Service/Repository，未改 Schema V17，未触碰真实账本/
  旧 MDB/发行物，未提权，未 push。

## 2026-11-13 G0-1 安全验收重构提案检查点

- 实际 HEAD：以 `git log -1` 为准（本检查点之前为 `450bd84`）；工作区仍只有
  3 个 R6/R7 遗留修改和用户未跟踪目录。
- 用户确认：Mimosa 非必选安全工具；不接受已知缺陷无限期阻断，也不批准跳过
  真实安全验证。G0-1 保持 **BLOCKED**，全部 Mimosa 原始证据保留。
- 新方案（独立于 Mimosa）：
  - `tools/security/BillingSecurityGate.mjs`：staged Java 路径/符号链接校验、
    javac 属性化 SQL 检查、本地 Semgrep 规则；工具失败 fail-closed；
  - `tools/security/semgrep/java-security.yml` + `Test-SemgrepRules.ps1`：
    SQL/命令直接拼接、MD5/SHA-1、DES/RC4；unsafe 3 / safe 0；
  - `tools/security/Test-BillingSecurityGate.mjs`：参数绑定/固定 SQL/非 SQL
    放行；直接/跨文件 SQL、MD5、命令拼接、符号链接、工具故障拒绝；真实 hook
    哈希不变；
  - `tools/security/DependencyInventory.mjs` + policy：32 包、30 未知、
    2 项策略；`OsvDependencyCheck.mjs`：28 unique / 0 known / 0 unknown，
    OSV 未命中非证明；OWASP CI 待接；
  - `tools/security/Test-SecurityAcceptance.ps1`：现代 22 + 正式 119 安全测试，
    `SECURITY_ACCEPTANCE_VERIFIED`，真实 hook 未替换。
- 证据：`evidence/security-refactor/20261113-211334/`；提案
  `GATE0_SECURITY_ACCEPTANCE_REFACTOR_PROPOSAL.md`。
- 状态：G0-1 **BLOCKED**；G0-2 **PASS**；Gate 0 **BLOCKED**；新方案
  **待用户批准**；真实 hook 未改动；未接真实账本/敏感 Service/正式迁移。
- 审批请求：批准新方案作为 G0-1 替代评估基础；批准并行 gate；批准最终替换
  hook（备份/回滚）；批准联网 CI 的 OWASP 交叉验证；接受 OSV 未命中非证明/静态规则有限/无 sealed ledger 等残余风险。
- 未做：未自动禁用/替换 Git Hook，未把 `SECURITY_ACCEPTANCE_VERIFIED` 写成
  `G0_PASS`，未 push/提权/触碰真实数据。

## 2026-11-13 独立安全体系审批与 Hook 替换验证检查点

- 实际 HEAD：以 `git log -1` 为准（本检查点之前为 `9df098d`）；工作区仅
  3 个 R6/R7 遗留修改和用户未跟踪目录。
- 用户 V7.1 审批：1 新体系 **APPROVED**；2 并行门禁 **APPROVED**；
  3 正式 Hook 替换 **CONDITIONALLY_DEFERRED**；4 依赖 CVE
  **APPROVED_WITH_CONDITIONS**；5 残余风险 **ISOLATED_DEVELOPMENT_ONLY**。
- 新标准：`GATE0_SECURITY_ACCEPTANCE_STANDARD_V2.md`，含 20 项控制状态、
  正式准入条件、残余风险与取代 Mimosa 路径。G0-1 仍 **BLOCKED**。
- Hook 替换临时验证：`Test-BillingSecurityHookReplacement.mjs` →
  `HOOK_REPLACEMENT_CONTROLS_VERIFIED`：
  - 安装/正常提交/SQL 注入/弱加密/符号链接/工具缺失/不完整输出/Hook 损坏；
  - 旧 Hook 备份/恢复 SHA 一致；
  - 全新 clone（空格+中文路径）安全通过、注入拒绝；
  - 真实 `.git/hooks/pre-commit` 哈希前后不变（`373de4fe…`）。
  - 审批请求：`HOOK_REPLACEMENT_APPROVAL_REQUEST.md`；证据
    `evidence/security-refactor/hook-replacement-*/`。
- 状态：G0-1 **BLOCKED**；G0-2 **PASS**；Gate 0 **BLOCKED**；真实 Hook
  **未替换**；正式数据/敏感 Service/正式迁移 **未接入**。
- 下一步：P1 D-11 双口径真实实现/合成回归（已有基础，继续补强）；
  P2 D-08～D-10；P3 期初建账；P4 ZIP 缺口；P5 依赖 CVE/规则扩展/待批
  Hook 替换；P6 MDB 范围等待最终决策。
- 未做：未自动替换 hook，未 push/提权，未触碰真实账本/旧 MDB/发行物。

## 2026-11-13 V7.2 Hook 正式替换 / OSV 交叉核对检查点

- 实际 HEAD：以 `git log -1` 为准（本检查点前为 `7070d16`）；工作区仅
  3 个 R6/R7 遗留修改和用户未跟踪目录。
- Git Hook 已按 V7.2 正式替换：
  - 旧 Mimosa Hook `373de4fe...`，双备份：
    `build/security-hook-backup/pre-commit.mimosa-373de4fe` 和
    `.git/billing-security-hook-backup/20261113-212251/pre-commit`；
  - 新 Billing Hook `3d0098ac...`；
  - 首次真实提交 `7070d16` 输出 `BSG_OK staged=1 java=0`；
  - 安装后失败关闭复核 `HOOK_REPLACEMENT_CONTROLS_VERIFIED`；
  - 回滚：`Uninstall-BillingSecurityHook.ps1 -BackupDir ...`，恢复旧哈希。
- 依赖 CVE：OSV 公开 API 查询 28 个唯一运行时坐标，0 known / 0 unknown；
  32 条目与 28 坐标差异为 4 个 JavaFX 平台 classifier 重复；
  详见 `DEPENDENCY_CVE_CROSSCHECK_REPORT.md`。OSV 未命中非证明。
- P1/P4：D-11 双口径 CSV/服务（28 项）、便携中文/空格路径
  `PORTABLE_UNICODE_PATH_VERIFIED`。
- 状态：**G0-1 仍 BLOCKED**（旧 Mimosa 历史阻断记录保留）；**G0-2 PASS**；
  **Gate 0 BLOCKED**；新体系方向已批、Hook 已替换，但正式数据/发行仍未批准。
- 仍需审批：联网 CI OWASP/OSV；MDB 范围最终决定；残余风险（OSV 未命中非证明/
  静态规则有限/无 sealed ledger/非 Java 提交范围）。
- 未做：未接真实账本/敏感 Service/正式迁移；未 push/提权/破坏性清理。

## 2026-11-14 MDB 范围变更与期初受权写入检查点

- 实际 HEAD：以 `git log -1` 为准（本检查点前为 `89a731c`）；工作区仅
  3 个 R6/R7 遗留修改和用户未跟踪目录。
- 用户决议：真实小管家 MDB 迁移 `OUT_OF_CURRENT_RELEASE_SCOPE / USER_APPROVED`；
  解码/映射/预演/测试/证据全部保留；未来恢复需重新授权、备份、只读预检、隔离验证。
- 空白账套/期初建账成为当前发行必选功能：
  - 新增正式 `TradeOpeningBalanceService`：
    `OPENING_BALANCE` 单据（APPROVED→POSTED）、库存流水、成本池/层/分录、
    应收/应付子账、期初资金转入、幂等键/同日防重复、审计、失败回滚；
  - `TradeOpeningBalanceServiceTest` 5/0/0/0，含期初后采购入库、销售出库、
    收款项核销闭环；
  - 正式全量回归 `mvn -o -B test`：1302 / 0 fail / 0 error / 21 skip。
- 状态：`TradeOpeningBalanceService` = `ISOLATED_VERIFIED`；总账凭证映射、
  冲销/重开流程、正式 UI 接线待做；Gate 0 V2/正式数据接入独立审批。
- 未做：未接真实账本/敏感 Service/正式迁移；未 push/提权/破坏性清理。


## 2026-11-14 V1.0 期初全链路（总账凭证→冲销→UI）检查点

- 实际 HEAD：以 `git log -1` 为准（本检查点前为 `6116c3e`）；本轮改动未提交前
  工作区含本批新文件与 3 个 R6/R7 遗留修改。
- 阶段二（期初总账凭证映射）`ISOLATED_VERIFIED`：
  - `TradeVoucherService.createOrPostOpeningVoucher`（期初专用、直连过账、同源同规则唯一）；
  - `TradeOpeningBalanceService` 四类开证：库存 Dr1201/Cr3001、应收 Dr1101/Cr3001、
    应付 Dr3001/Cr2001、资金 Dr1001或1002/Cr3001；分录带往来/资金/仓维度，
    business_event_id 与源单据一致可追溯；
  - `Line` record 转公开；`TradeServices` 接线 `voucherService`。
- 阶段三（期初冲销/重新初始化）`ISOLATED_VERIFIED`：
  - `TradeVoucherService.createOrPostOpeningReversalVoucher`（镜像借贷、原凭证 REVERSED）；
  - `TradeOpeningBalanceService.reverse`：单据 VOIDED、成本池/层/分录反做、
    库存负向流水、应收/应付 VOID、资金以新补偿转账+原转账 VOID；
  - 下游保护：期初后业务单据/有效收付款/非期初 POSTED 转账一律拒绝；
  - `existsOpeningBalance` 排除 VOIDED，冲销后同日可重新建账；
  - 新仓库方法（全部参数绑定）：findPostedOpeningBalanceDocumentIds、
    existsBusinessDocumentOnOrAfter、existsNonVoidPaymentOnOrAfter、
    existsNonVoidDisbursementOnOrAfter、markReversed(VOID)、
    findPostedTransfersByEventIds、existsPostedTransferOnOrAfterExcludingEvents。
- 阶段四（JavaFX 正式界面）`ISOLATED_VERIFIED`：
  - `trade_workbench.fxml` 新增「期初建账」Tab；`TradeWorkbenchController.openingView`；
  - `TradeActionDialogs.openingBalance/reverseOpening`（行级表格编辑、权益账户、
    原因必填，写路径全部经 Service）；
  - `TradeGuiE2ETest#openingBalanceLoopThroughRealWindows`（真实窗口：建账→断言
    单据/库存/往来/资金/总账/试算平衡→冲销归零→重新建账）。
- 测试：`TradeOpeningBalanceServiceTest` 9/0/0/0；正式全量回归
  `mvn -o test`：1306 / 0 fail / 0 error / 21 skip（BUILD SUCCESS，
  `build/full-regression-opening.log`）；首轮 11 个失败为并发编译污染
  target/classes 的假象，重跑后消失。
- 状态：期初建账→总账凭证→冲销→重新建账→GUI 闭环 = `ISOLATED_VERIFIED`；
  Gate 0 仍 BLOCKED；未接真实账本/敏感 Service/正式迁移。
- 未做：未 push/提权/破坏性清理；未修改 Schema V17；未动 6 个正式资产与
  112 个旧系统原件。

## 2026-11-14 D-11=B 双口径应收账龄正式侧落地检查点

- 正式模块新增 `TradeReceivableAgingService`（D-11=B：开票账龄
  0-30/31-60/61-90/90 天以上 + 到期逾期 未到期/1-30/31-60/61-90/90 天以上/
  无到期日单列；缺到期日绝不推断；不自动坏账；VOID 与零余额不参与）。
- 数据源 `TradeSettlementRepository.agingSourceRows`（biz_receivable JOIN
  biz_document 开票日 JOIN biz_party；全参数绑定）；`TradeServices`
  新增 `receivableAgingService()`（RECEIVABLE_PAYABLE BROWSE 授权）。
- 跨模块口径一致性：正式与 p5-modern 无构建依赖，采用共享金向量对账——
  `TradeReceivableAgingServiceTest`（正式，2/0/0/0，5 笔应收含部分收款/
  无到期日，全桶断言）与 `TradeAgingGoldenVectorTest`（billing-integration，
  2/0/0/0，同一场景经 `ApprovedFinancePolicy.receivableAgingDual` 逐桶相等）。
- 双回归：正式 1309 / 0 / 0 / 22 skip BUILD SUCCESS（skip +1 = 新 GUI E2E
  无环境变量按设计跳过）；集成 145 / 0 / 0。
- 边界：读-only，无 UI 出口（后续报表页接线另做）；未接真实账本。
- 提交：本检查点对应提交见 `git log`（feat(finance) aging）。

## 2026-11-14 D-11=B 账龄 UI 出口检查点

- 工作台「会计」页新增 D-11=B 双口径账龄卡（`TradeWorkbenchController.agingCard`）：
  截止日选择 + 刷新、开票账龄/到期逾期两张表、汇总行（未结金额/笔数/缺到期日笔数）；
  无往来浏览权限或读取失败时明确降级提示，不做任何写操作。
- `TradeGuiE2ETest#openingBalanceLoopThroughRealWindows` 追加会计页账龄断言：
  期初建账后汇总显示「缺到期日 1 笔」——真实窗口 1 / 0 fail / 0 error，
  截图已刷新（`evidence/v1-opening-gui/screenshots/opening/`）。
- 该 GUI 测试方法位于受保护工作区文件 `TradeGuiE2ETest.java`（纯新增，
  未提交该文件以维持 R6/R7 修改保护边界不变）。

## 2026-11-14 账龄 CSV 导出按钮检查点

- 「会计」页账龄卡新增「导出 CSV」按钮（`agingExport`）：FileChooser 保存、
  UTF-8 写出 `trade.receivableAgingService().exportCsv`（与 p5-modern
  已批政策格式逐字节可比），失败 Toast 提示；无写库行为。
- 真实窗口 GUI E2E 重跑 1 / 0 fail / 0 error（截图 19:57 后再刷新）。

## 2026-11-14 D-08/09/10 正式侧毛利与库存周转检查点

- 正式模块新增 `TradeGrossProfitService`：
  - D-08=A：销售成本 = 5001 期间净额（借−贷），退货在退货过账期自动贷方负向恢复；
  - D-09=A：净销售 = 4001 期间净贷方（不含税，退货 4101 单列，折扣单据层净额化）；
    毛利 = 净销售 − 退货 − 销售成本；
  - D-10=A：平均库存 =（期初+期末）/2 以元呈现；期初取数含期间首日的期初建账凭证
    （`accountOpeningBalance`：首日之前全部 + 首日 DOC_OPENING_*/OP_OPENING_*）；
    周转率 scale 4、周转天数 scale 2，平均库存为 0 时未定义；期间显式必填。
- `TradeVoucherRepository` 新增 `accountNetWithinPeriod` / `accountSignedBalanceAsOf` /
  `accountOpeningBalance`（全参数绑定）。
- 金向量对账：正式 `TradeGrossProfitServiceTest` 4/0/0/0（含退货负向恢复与
  异人审核退货流程）≡ modern `TradeProfitGoldenVectorTest` 4/0/0/0。
- 双回归：正式 1314 / 0 / 0 / 22 skip BUILD SUCCESS；集成 149 / 0 / 0。
- 边界：只读；未接 UI 出口（毛利/周转报表页接线后续做）；未接真实账本。

## 2026-11-14 毛利/周转 UI 出口检查点

- 「会计」页新增 D-08=A/D-09=A/D-10=A 毛利与库存周转卡（`grossProfitCard`）：
  显式期间（起止 DatePicker）+ 刷新；汇总行输出净销售/退货/销售成本/毛利与
  期初/期末/平均库存、周转率、周转天数；无权限或失败时明确降级提示，只读。
- `TradeGuiE2ETest#openingBalanceLoopThroughRealWindows` 追加毛利卡断言
  （毛利 ¥0.00、期末库存 ¥1,000.00）；真实窗口 1 / 0 fail / 0 error。

## 2026-11-14 V2.0 统一报表与最新 ZIP 候选检查点

- 实际 HEAD：以 `git log -1` 为准（本轮序列 c06bdc1 → 1b11876 → ZIP 构建）。
- 阶段一审计：`UNIFIED_REPORT_AUDIT_V2.md`（GAP-1..5 + 映射表）。
- 阶段二/三：GAP-1 COST 门禁 fail-closed（family 夹具测试，含撤权拒绝）；
  GAP-4 应付账龄正式服务+金向量对账（正式 2/0/0/0 + modern 1/0/0/0）；
  GAP-3 ReportGateway `POLICY_APPROVED_FORMAL_ADAPTER_REQUIRED`（6/0/0/0）；
  GAP-2/5 报表中心新增 4 个商贸 Tab（商贸经营/毛利与周转/往来账龄/凭证查询），
  复用中心期间导航，导出 CSV（BOM+公式中和）+ 打印预览，撤权立即清空重载；
  架构测试抓到 Money 换算违规已修（Money.ofMinor 单入口）。
- 阶段四：`Build-RcCandidate.ps1 -SkipTests`（回归已先行重跑）→ `APP_IMAGE_BUILT`；
  `Build-RcPortable.ps1` → `PORTABLE_ARCHIVE_BUILT`（187 项，74.7MB）；
  `Verify-RcProvenance.ps1` → `RC_PROVENANCE_VERIFIED`（219 哈希 0 失败）；
  MANIFEST：sourceCommit=`1b118763eb4ac5e08410bb55663e5dc935d1263c`，
  formalWorktreeClean=True；jar 内新能力类与 FXML Tab 均在（jar tf/解包核对）；
  **打包 jar 功能探针**（`ZIP_CAPABILITY_PROBE_PASS checks=10`）：期初→试算平衡→
  双口径账龄→应付账龄→毛利 COST 拒绝→冲销归零→重新建账，全部对打包 jar 运行。
- 阶段五：`Test-RcPortableAcceptance.ps1` → `PORTABLE_DEPLOYMENT_VERIFIED`
  （A/B 双部署、B 初始 0 账单、A/B 库哈希不同、GUI 窗口、同版本替换、备份恢复
  145 账单、导出 144 行 BOM/表头、损坏库 exit 2 文件字节不变、坏 data.dir exit 5、
  恢复后一致、真实账本未动）；中文+空格路径部署 + CLI stats PASS（数据目录 ACL
  收紧后应用自身隔离检查接受）。
- 全量回归（本轮重验）：正式 **1316 / 0 / 0 / 22 skip BUILD SUCCESS**；集成 **150 / 0 / 0**；
  期初 GUI E2E 1 / 0 / 0（含统一报表入口断言）。
- 状态：统一报表入口=ISOLATED_VERIFIED；ZIP 候选=最新 HEAD、能力实证；
  Gate 0 仍 BLOCKED；25 数据集正式适配维持失败关闭；MSI 未验证；不宣称 FINAL_PASS。
- 证据：`evidence/v2-zip-candidate/`（MANIFEST/STATUS/RC_PROVENANCE/PORTABLE_STATUS/
  PORTABLE_ACCEPTANCE/ZIP_CAPABILITY_PROBE.txt + 探针源）。
- 未做：未 push；未动真实账本/正式迁移/发行物；受保护 3 文件维持未提交。

## 2026-11-15 V3.0 终局差距清零检查点

- 实际 HEAD：`44fe22b`（ZIP 候选同源）；工作区仅 3 个受保护 R6/R7 修改。
- ZIP 真实性审计：构建后提交（5b25f86/a7ce8e4）对 src/main+resources+pom.xml
  **diff=0**；ZIP 内 jar 哈希=探针所用 input jar 哈希（b881cdb4…，旧候选）；
  随后载荷变更（分页打印）→ **候选从 44fe22b 重建**（jar `097546cb…`、
  zip `80c8932b…`、187 项）+ `RC_PROVENANCE_VERIFIED`。
- 22 skip 全分解并清零残留：20 GUI（BILLING_P4_R2_GUI_DIR 全套 19 过 + native
  picker `BILLING_P5_NATIVE_EXPORT_DIR` 1 过，全部当前 HEAD 真实窗口）+
  2 符号链接（G0-2 管理员 PASS 证据）。登记见 MASTER_TEST_LEDGER。
- Gate 0 V2 技术收口：Semgrep `billing-java-sql-concat-widened`
  （format/method 左右/字段/三段链，分支级 metavariable 限定）——样例 6/6 正例
  （首版漏 method-left，样例验证抓到后补齐）、0 反例、全库 422 文件 0 FP；
  fresh-checkout classpath/工具缺失/超时/输出损坏全部失败关闭（代码核对）。
- 统一报表商贸 Tab 验收：跨期切换 fail-closed E2E（期初开票日晚于上月截止 →
  拒绝出账）；分页打印（tradePrintPageCount 单测 + 页眉/页脚/续页）；主题/DPI
  矩阵证据（r5-visual-…，当前 HEAD）。
- 打包 jar 业务探针扩展至 17/17（期初→采购→销售→制证→收付款核销→账龄×2→
  COST 门禁→下游保护拒绝→干净账本冲销归零→重新建账）。中间抓到探针自身
  两处期望值/位置错误（非产品缺陷），已修正。
- 最终回归：正式 **1318 / 0 / 0 / 22** BUILD SUCCESS；集成 **150 / 0 / 0**。
- 差距表：`V3_FINAL_GAP_TABLE.md`（A 发行必选 9 项全实证；B 用户批准 3 项；
  C 外部环境 4 项；D 自主队列 4 项）。
- 提交序列：21d52ee(skip 台账) → Semgrep 拓宽 → 2af4069 后续 → 44fe22b(分页) →
  462eb83(证据链) → 本检查点。

## 2026-11-15 V3.1 最终差距清零检查点

- 实际 HEAD：`1291d45`（ZIP 候选同源）；工作区仅 3 个受保护 R6/R7 修改。
- **D1（6096dd8）**：存储故障注入 3/0/0/0（真实 ACL 拒绝×2 + 备份审计留痕/无半成品/
  重试成功 + 导出故障无零字节文件）+ **真实产品缺陷修复**：DataSafetyViewModel
  reload() 后台线程改 FX 属性崩溃（后台任务死亡→loading 卡死→恢复按钮静默失效）
  → FX 变更全部 Platform.runLater 调度；UI 备份/恢复真实窗口 E2E 1/0/0
  （备份→PIN 再验证→数据变化→确认字「恢复」→再验证→重启提示取消→持久化回滚）。
- **D2（32f4889）**：空账本不变量 3/0/0/0（空态全零、期初→重启持久化→冲销归零→
  重建完整；冲销后成本池保留 0 行=审计语义）。
- **D3（6c609a6）**：凭证穿透服务（DOCUMENT/FUND_TRANSFER/OPERATION_EVENT 来源解析、
  冲销双向链、孤儿凭证诚实「来源不存在」、BROWSE 门禁）+ 3/0/0/0（全凭证类型/
  双向冲销链/权限拒绝）+ 报表中心凭证 Tab 溯源钻取对话框。
- **D4（1291d45）**：字节级可重现构建 PASS——JAR（outputTimestamp，双 clean 构建
  一致）、app-image（双 jpackage 实例 186 项 diff=0）、ZIP（mtime 归一+解除只读+
  .NET ZipFile 替代 Compress-Archive 空目录时间戳，双构建 SHA-256 一致）。
- 最终链（串行）：正式 **1328 / 0 fail / 0 err / 23 skip** BUILD SUCCESS（含
  StorageFaultInjection 3 + EmptyLedgerInvariants 3 + TraceService 3 + 分页 2 新增）；
  集成 **150 / 0 / 0**；候选 sourceCommit=`1291d45…`，jar=`92e3a831…`（可重现），
  zip=`0e1e994a…`（186 项），`RC_PROVENANCE_VERIFIED`，探针 **17/17**，
  `PORTABLE_DEPLOYMENT_VERIFIED`（A/B 哈希不同）。
- 23 skip 分解不变：20 GUI 环境变量门控（均已真实窗口执行过）+ 2 符号链接
  （G0-2）+ 1 native picker 环境变量门控（已执行过）。
- 差距表：A6 升级为 PASS（含可重现构建）；B/C 类不变待批/待环境；D 队列完成。
- 证据：`evidence/v2-zip-candidate/`（MANIFEST/PROVENANCE/PORTABLE_*/探针 V3.1）。

## 2026-11-15 V3.1 增量收尾检查点

- D5（51b7407）：ReportGateway 25 数据集在 FORMAL_UNCONFIGURED 下逐项 run/export
  失败关闭验证通过（7/0/0/0）——Gate 0 边界三件套（5 页 Shell / 6 读端口 /
  25 数据集）全部有逐项正反例。
- B 类审批材料就绪：`GATE0_B1_APPROVAL_REQUEST.md`（证据表+残余风险+批准后动作），
  状态 WAITING_USER_APPROVAL；用户回复「批准/驳回+日期」即登记 D-13。
- 当前等待：B1 用户批准（唯一阻断正式数据接入的事项）；其余自主任务队列清空，
  后续工作依赖批准结果或新指令。

## 2026-11-15 V3.3 Gate 0 条件就绪检查点

- 实际 HEAD：`2efbd3f`；工作区仅 3 个受保护 R6/R7 修改；**应用源码零变更**
  （`git diff cfd8ed8..HEAD -- src/main src/test pom.xml` = 0 行 → 未重复全量回归）。
- G0V2-13：`tools/security/CveGovernanceScan.ps1`（失败关闭：工具缺失/覆盖失败/
  OSV 不可用/PARTIAL_UNKNOWN/输出损坏全部非零退出；Skip 语义修复为
  `SCAN_SKIPPED_NO_CVE_VERDICT`，杜绝"跳过=通过"）+ 计划任务
  `BillingCveWeeklyScan`（周一 09:00，schtasks 查询证据）；首跑 25/25 包
  0 known；`CVE_GOVERNANCE_REPORT.md`；真实周触发=CONFIGURED_NOT_YET_OBSERVED。
- G0V2-19：门禁扩展 staged ps1/fxml/sql/yml/yaml/json/cmd/bat（IEX/Encoded/
  下载执行/FXML script/xp_cmdshell/动态 EXECUTE/凭据字面量）；零 FP 全库普查后
  启用；控制套件 15/15（含 7 新用例）；真实提交 BSG_OK。
- G0V2-17：`Seal-EvidenceLedger.mjs` 追加式 SHA-256 链（自测 4 场景 PASS：
  改内容→头变化、改存证→exit2、重排→exit2、尾截断→经发布头对比可见）；
  证据树两轮封印：540 项 → 543 项，current head `5a5d8287…`（1083 行账本已提交）。
- G0V2-15：验收计划（M1–M9 + D1–D5）+ `Test-WindowsMultiUserIsolation.ps1`
  （Seed/CrossCheck/Report，仅读、不改安全策略）；Seed 沙箱干跑 PASS
  （statsExit=0、宽 ACL 条目=0）；实机 EXECUTION_BLOCKED。
- 矩阵：`GATE0_V2_STANDARD_COMPLIANCE_MATRIX.md`（20 控制：VERIFIED 16、
  PARTIAL 2、EXECUTION_BLOCKED 1、历史 BLOCKED 1；§4 七条件对齐表）；
  `DATASET_FORMAL_ADAPTER_READINESS_MATRIX.md`（25 条逐条，A_READY×25、
  0 接入、无自动回退）。
- B1 版本化：`GATE0_B1_APPROVAL_REQUEST_V2.md`（v1 保留）+
  `GATE0_B1_INDEPENDENT_AUDIT_V2.md`（逐项处理：EV-12 RESOLVED（表述）、
  N-01/N-03 PARTIALLY_RESOLVED、N-02 UNRESOLVED-EXTERNAL、N-04 RESOLVED、
  N-05 维持残余；结论 READY_WITH_CONDITIONS，剩余条件收敛为 Q1–Q5）。
- 最终状态保持：`B1=PENDING_USER_DECISION` / `FORMAL_ACCESS=DISABLED` /
  `GATE0=NOT_APPROVED`。用户决定 Q1–Q5 前无进一步可自主闭合的准入条件。

## 2026-11-17 V4.9 + V5.0 检查点（最新）

- HEAD（检查点）：`c9a91c0`（`d6075cc` V4.9 → `2ba5441` V5.0 文档 → `2f7b811`/`c9a91c0` 证据封印）；
  基线 `1f3ffa89d549b04f3f8cb9347d4e93ed2206f220`；分支 `feature/trade-fusion-p4-r1-closure`。
- 证据链：`EVIDENCE_LEDGER_VERIFIED entries=6819 head=6bc3bf2c…`（含正式全量 1329/0/0/23、最终来源核对与 GUI 全套日志）；
  正式真实窗口 GUI `TradeGuiE2ETest` **21/0/0/0**（574.4s，含原生保存对话框）。
- 工作区：仅 3 个受保护文件本地修改（`TradeGuiE2ETest.java`、`native-save-picker.ps1`、`R6CallGraph.java`）+ 本轮 p5 代码/测试/文档。
- 本轮成果：
  - V4.9：formal-isolated **55/0/0/0**；全 reactor **339/0/0/0**；修复 D49-01（适配器无会话读取）与 D49-02（退出竞态）；
  - V5.0：ZIP `BillingRC-2.1.0-portable.zip`（`21386f6b…`）两次构建一致；`RC_PROVENANCE_VERIFIED`；
    双部署/恢复/损坏拒绝/中文空格路径 PASS；许可证 32/32 + Temurin OK。
- 下一项可直接执行操作：
  1) 若用户批准 C：把 25 数据集/智能库存/统一壳按差异清单接入正式载荷并重建验收；
  2) 若用户批准 D：在受控备份下做真实账本只读核对；
  3) 若用户确认 Q7：更新 `ASSET_PROVENANCE.md` STATUS 并重跑 LicenseAudit；
  4) 若用户处置受保护文件：决定其本地修改是否提交（GUI 全套本轮已执行 21/0/0/0，无需为验收重跑）。
- 外部阻塞：G0-1（供应商）、R7-EXC-001（用户）、真实双用户/DPI/打印（环境）、Q9（用户政策）。
- 真实数据保护：`FORMAL_USER_DATA_ACCESS=DISABLED`；本轮所有测试仅用隔离 SQLite；真实账本元数据未变化。
- 测试通过/失败/跳过：p5-modern 339 通过 / 0 失败 / 0 跳过；正式模块全量 1329 通过 / 0 失败 / 23 跳过
  （2 符号链接需管理员 + 21 真实窗口用例已用环境变量全部执行通过）；GUI 全套 21/0/0/0。

## 2026-11-17 V5.1 独立审计检查点（最新）

- 审计提交 HEAD：`755fa363aea36b1e82c843e4a5568377311eea7a`（V5.1 审计/修复提交；其后仅文档检查点）；
  基线 `51af658`（候选指南修正）；工作区仅 3 个受保护文件 + 既有未跟踪构建产物。
- 当前候选：ZIP `e32d7e87…`（201 项，75 607 560 字节），sourceCommit `51af658`，
  正式源码等价 `1f3ffa8`，JAR `92e3a831…`，Temurin 21.0.13，Schema v17。
- 真实性结论：最终 JAR **0 个**现代工作台/25 数据集/决策中心类；正式导航无这些入口；
  现代能力仅隔离候选，不得冒充正式产品。
- 测试：现代 reactor **340/0/0/0**；formal-isolated **56/0/0/0**；财务/恢复抽查 7/0；
  `RC_PROVENANCE_VERIFIED`；`PORTABLE_DEPLOYMENT_VERIFIED`；`PORTABLE_UNICODE_PATH_VERIFIED`；
  ZIP 载荷冒烟 exit 0（Schema v17、主窗口、首页、自动备份、干净关闭）。
- 新发现：F-V51-01 恢复“改名→复制”中断窗口（P2）：下次启动建空账本，原库在 `.replaced_`，
  人工改回可完整恢复；包内手册已写明；启动守卫修复需 C 审批。
- 已修复：包内过时 `USER_GUIDE.md`（旧版称无期初向导/智能库存原型）已重写并重建候选。
- 证据链：`EVIDENCE_LEDGER_VERIFIED entries=7579 head=9fe08648…`。
- 下一项可直接执行操作：等待用户 A–E/Q7/Q9 决策；批准 C 后接入现代载荷并重跑正式回归；
  批准 D（只读）后做真实账本只读核对；Q7 确认后更新素材登记并重跑 LicenseAudit。
- 外部阻塞：真实双用户（无授权凭据）、混合 DPI（需第二显示器）、打印自动化、长时、磁盘满、
  G0-1、R7-EXC-001、CVE CI。

## 2026-11-17 V6.0 终局工程检查点（最新）

- 工程/文档提交 HEAD：`5063dbb`（其后仅检查点文档）；产品候选 sourceCommit：`0eec14b`；
  ZIP `468add90…`（206 项），JAR `d247724e…`；
  Temurin 21.0.13；Schema v17；两次构建逐字节一致；`RC_PROVENANCE_VERIFIED`（243/0）。
- 已完成：恢复状态机/staging/启动守卫（8/0）；现代工作台/25 数据集/决策中心进入正式 JAR 与导航；
  数据集 CSV 导出；真实 A4 打印到 PDF（5 页）；Q7 素材确认；2.1.0 可重现现代依赖。
- 测试：正式全量 **1342/0/0/23**；现代 reactor **340/0/0/0**；真实窗口 GUI 21/0；
  5000 轮扩展压测 0MB/线程 5→5。
- 候选验收：双部署/恢复/中文空格/启动/重启/损坏拒绝 PASS；ZIP 冒烟实际加载
  `datasets.fxml` 与 `decision_center.fxml`；LicenseAudit 37/37 + 素材 OK；OSV 0。
- 证据链：`EVIDENCE_LEDGER_VERIFIED entries=9153 head=e0d615a5…`。
- 下一项可直接执行操作：
  1) 用户批准 D（建议先只读）→ 受控备份后真实账本只读核对；
  2) 用户批准 B → 新隔离账套有限家庭试点；
  3) R7-EXC-001 批准/拒绝/重构；
  4) G0-1 补偿接受或等供应商；
  5) 真实第二用户（用户已拒绝）/混合 DPI/1h-3h/磁盘满按环境补测。
- 外部阻塞：真实第二 Windows 用户（用户不提供）、G0-1、R7-EXC-001；混合 DPI/1h-3h/磁盘满 NOT_VERIFIED。
- 真实数据保护：`FORMAL_USER_DATA_ACCESS=DISABLED`；本轮未访问真实账本。

## 2026-11-17 V6.1 最终审计检查点（历史）

- 候选：sourceCommit `57da5be`；ZIP `b505f475…`（206 项，77 224 818 字节）；JAR `1db8b956…`；
  两次构建逐字节一致；`RC_PROVENANCE_VERIFIED`（243/0）。
- 状态：`ENGINEERING_COMPLETE + FINAL_AUDIT_COMPLETE + RELEASE_CANDIDATE_VERIFIED +
  READY_FOR_MANUAL_ACCEPTANCE + FINAL_RELEASE_PENDING_USER_APPROVAL`。
- 测试：正式 **1347/0/0/23**；现代 reactor **341/0/0/0**；GUI 21/0；恢复 12/0；
  25 集全管线 8/0；现代集成 5/0；真实打印 1/0；1h 稳定性 57 844 轮/31MB/线程 5；OSV 0。
- V6.1 修复：智能库存撤权旧成本残留/迟到计算结果；数据集分组及初始化；包内手册导航组名。
- 候选验收：双部署/备份恢复/损坏拒绝/中文空格 PASS；ZIP 冒烟加载 datasets/decision_center。
- 证据链：`EVIDENCE_LEDGER_VERIFIED entries=9968 head=1088921a…`（含 V6.1 全部审计日志/PDF/清单）。
- 下一步：用户按 `V61_MANUAL_ACCEPTANCE_PLAN.md` 人工验收；D/B/E、R7、G0-1 待决定；
  3h/多 DPI/磁盘满为 NOT_VERIFIED。
- 真实数据保护：`FORMAL_USER_DATA_ACCESS=DISABLED`；未访问真实账本。

## 2026-11-18 V6.1 字号/弹窗/权限验证补丁检查点（最新）

- 检查点：功能提交 `5e9ce93`（`fix(v6.1): keep login window inside the available desktop on small or high-DPI screens`）；
  文档/证据提交 `5af56f8`；产品候选 sourceCommit：`5e9ce93f30903f236941339234ad448c509a059b`。
- 候选：ZIP `build/r12-portable/BillingRC-2.1.0-portable.zip`
  SHA-256 `465a1d777d51a9a45bb22f2f4f907d142bd219b96997f6817e37f44f1dae9954`
  （206 项，77 228 649 字节）；JAR `b4d3a7a9b11bffe1e6014b96ff1d81a708cd26bdf65eeeab54d3c9a929af19ef`；
  Temurin 21.0.13+9；Schema v17；两次独立 jpackage+ZIP 逐字节一致。
- 内容：
  - 字号档位新增 150%/175%/200%；`ThemeManager.applyDialogSize` 让登录、PIN 二次验证、错误、
    确认、账户/预算/固定账单/交易/凭证、商贸表单/详情/文本输入弹窗随字号放大；
  - 登录窗口目标 960×660（内容上限 900×600），并按桌面可用区域收缩高度/字号，避免小屏高 DPI 时窗口超出屏幕；二次验证 PIN 框最小 640×300；
  - `TradeWorkbenchController` 保存功能/仓权限前自动 `MemberLoginDialog.reverify` 并
    `adoptReverified`；`SecuritySession.notifyPermissionsChanged` 隔离单个监听器异常；
  - 手册/快速上手/设置页提示更新；人工验收新增 T31。
- 测试：正式全量 **1350 / 0 / 0 / 23 skip**（新增 `DialogSizingTest` 2、`SecuritySessionListenerTest` 1），
  日志 `build/font-dialog-final2-full.log`；`FxmlLoadTest` 13/0、`AllButtonsSmokeTest` 1/0、
  `SettingsAndThemeTest` 6/0、`UiErrorsTest` 6/0 均通过。
- 候选验收：`RC_PROVENANCE_VERIFIED`（243/0，formalSourceDiff=UNCHANGED）；
  `PORTABLE_DEPLOYMENT_VERIFIED`；`PORTABLE_UNICODE_PATH_VERIFIED`；
  ZIP 页面冒烟 `DATASETS`/`INVENTORY_AI` 均 exit 0 且日志确认 FXML 加载；
  LicenseAudit 37/37 + Temurin 21.0.13 + 13 素材 OK；OSV 依赖闭包未变，控制套件通过。
- Mimosa 深度扫描：**INCONCLUSIVE**（4 条既有 `tools/security`、`tools/trade` 静态污点 advisory，
  未涉及本轮 UI 文件；覆盖缺口为动态派发/规模），不据此宣称项目安全，历史 G0-1 仍 BLOCKED。
- 证据链：`EVIDENCE_LEDGER_VERIFIED entries=11647 head=33fd1b5a55a60b1ace19111b7ff2588f1d3f33d2615e3e6008af573f340a655d`
  （含正式全量日志、双构建、来源、便携/Unicode/页面冒烟、许可、Mimosa 原始报告）。
- 工作区保护：3 个历史受保护文件（`TradeGuiE2ETest.java`、`native-save-picker.ps1`、
  `R6CallGraph.java`）保持未提交修改；未访问真实账本。
- 下一步：把新 ZIP 交付用户人工验收；按 `V61_MANUAL_ACCEPTANCE_PLAN.md` 执行 T31；
  D/B/E、R7、G0-1 仍待用户决定；3h/多 DPI/磁盘满仍 NOT_VERIFIED。
