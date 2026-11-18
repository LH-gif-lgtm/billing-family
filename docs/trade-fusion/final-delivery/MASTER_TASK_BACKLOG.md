# 任务清单（唯一状态源）

状态：TODO / IN_PROGRESS / BLOCKED / VERIFIED / DONE。DONE 需真实验收证据。

| 编号 | 模块 | 内容 | 依赖 | 状态 | 验收 |
|---|---|---|---|---|---|
| R12-01a | 报表 | 25 数据集在集成层真实执行（字段/过滤/分页/权限/核销恒等） | R11 | DONE | 集成 31/31，提交 50210d2 |
| R12-01b | 报表 | 设计器工作台：字段/条件/排序/分组小计/合计/分页/方案保存恢复删除 | 50210d2 | DONE | 集成 36/36，提交 c288728 |
| R12-01c | 报表 | 列序/列宽/另存为/重命名/恢复列配置 | c288728 | DONE | 集成 38/38，提交 8735e2a |
| R12-01d | 报表 | legacyRun 删除、设计器 Stage 截图 | 8735e2a | DONE | 集成 39/39，提交 47d84ad |
| R12-01e | 报表 | 稳定字段 ID、旧 label 唯一迁移、隐藏字段警告、冲突/缺失错误反馈 | 47d84ad | DONE | 集成 42/42，提交见 HEAD |
| R12-01f | 报表 | 25 数据集导出全覆盖 + CSV 逗号/引号/换行转义 + 公式前缀中和 | R12-01e | DONE | 集成 107/107；无 EXPORT 全拒绝 |
| R12-01 | 报表 | 25 数据集 + 设计器完整收口（a–e） | R11 | DONE | 集成 42、原型 48、Stage 13 |
| R12-02a | 智能库存 | 共享模块 `billing-inventory-intelligence`；R11 全量使用 | R10/R11 | VERIFIED | 共享金标准 9 项 + 集成 26 项通过，提交 7d76dc7 |
| R12-02b | 智能库存 | R10 全量委托共享模块；包迁移与依赖白名单审计 | 7d76dc7 | DONE | reactor 全绿：共享 11、集成 26→31、原型 48（Stage 13）提交 0aa7739 |
| R12-03 | 财务口径 | 四项指标事实审计 + FinanceMetrics 契约 + 6 项金标准 | 正式成本审计 | DONE（政策已选；正式会计待验） | R12_FINANCE_METRICS_AUDIT.md；D-08..D-11 |
| R12-03b | 财务口径 | D-08～D-11 选项包 + 4 项数字示例测试 | R12-03 | DONE（政策已选；正式会计待验） | R12_POLICY_DECISION_PACK.md；FORMULA_TESTED，非正式默认 |
| R12-03c | 财务口径 | D-08=A/D-09=A/D-10=A/D-11=B 隔离实现：成本关联/退货类型、净销售与 COST 权限、周转期间与在途、开票+到期双口径、活动/预览 | R12-03b | DONE（USER_SELECTED / ISOLATED_IMPLEMENTATION_VERIFIED） | ApprovedFinancePolicy.java；25 项测试；集成 143/0/0/0；正式会计待验 |
| R12-04 | 授权契约 | 凭证端口 + 合成凭证 + 12 类负例 | R11 | DONE | 集成 54/54，R12_AUTHORIZATION_MATRIX.md |
| R12-04b | 授权契约 | ReportGateway 对 COST_LEDGER 或 costSensitive 定义在网关边界强制 COST（run/export）；目录/映射一致性 | R12-04 | DONE | 集成 98/98；成本敏感数据集×2 操作负例 |
| R12-04c | 授权契约 | 空模块集撤权不崩溃；MSI RemoveFile/快捷方式静态校验 | R12-04b | DONE | 集成 102/102；`INSTALLER_PACKAGE_VERIFIED` |
| R12-05a | UI | 凭证工作台迁移到 UI Kit（表格/分页/状态/权限拒绝） | R11 | DONE | Stage 4，提交见 HEAD |
| R12-05b | UI | 主题/缩放、3 尺寸矩阵、关键控件 Bounds/越界断言 | R12-05a | DONE（真实 DPI NOT_VERIFIED） | 集成 72/72 |
| R13-01 | 集成 | IntegrationBridge：默认无生产数据源、无回退、页面/模块/撤权校验 | R11 | DONE | 集成 65/65，本轮提交 |
| R13-02 | 集成 | IntegrationShell：导航/面包屑/身份/权限态；生产默认拒绝，合成模式可导航 | R13-01 | DONE | 集成 67/67（Shell 2 项 Stage） |
| R13-03 | 集成 | Shell 内五链路 E2E：采购/销售/调拨/核销/撤权，库存与应收通过 UI 断言 | R13-02 | DONE | Stage E2E 1 项（68/68），提交见 HEAD |
| R12-06a | 迁移 | 隔离迁移引擎（映射/隔离/幂等/回滚/对账） | 无 | DONE | 集成 60/60；MDB 解码未验证 |
| R12-06b | 迁移 | 只读 MDB SPI + 合成夹具 + 表/列映射 + Jackcess 真实 Jet 读取器 | R12-06a | DONE（能力保留）；真实迁移 `OUT_OF_CURRENT_RELEASE_SCOPE / USER_APPROVED` | 集成 100/100；生成 Jet 库只读解码；真实兼容 NOT_VERIFIED，不作为发行验收 |
| R12-06c | 迁移 | 迁移预演 GUI：合成校验/隔离/试迁/回滚/对账 | R12-06a | DONE | 集成 80/80，Stage 1，截图 r12/migration-* |
| R12-06d | 迁移 | 预演选择合成夹具文件；真实 MDB 仅探测并拒绝 | R12-06b | DONE | 集成 89/89；Stage 2 项；真实解码仍 NOT_VERIFIED |
| R12-06e | 迁移 | 幂等指纹按内容；回滚保留已提交标记；SPI 空单元格归一 | R12-06b | DONE | 集成 97/97；同数量不同内容与回滚重放用例 |
| R12-06f | 迁移 | Jackcess 4.0.8 只读真实 Jet 解码 + 依赖评审 + GUI 真实库只读预演 | R12-06b | DONE（能力保留）；真实迁移 `OUT_OF_CURRENT_RELEASE_SCOPE / USER_APPROVED` | R12_MDB_READER_REPORT.md；生成 Jet 库 100/100；非发行包依赖 |
| R12-06g | 迁移 | 预演映射状态表（对象/源表/源行/结构问题） | R12-06f | DONE | Stage 3 项；真实库加载后先看结构问题 |
| R12-06h | 迁移 | 重复库存键/凭证号隔离，禁止猜测合并 | R12-06e | DONE | 集成 101/101；重复行不导入 |
| R12-06i | 迁移 | 商品/往来/仓库/凭证编码去空白后再查重与导入 | R12-06h | DONE | 集成 108/108；带空格编码归一 |
| R12-07a | 安装 | 隔离 app-image 构建 + 沙箱启动冒烟 | 无 | DONE | 提交见 HEAD；176MB；217 哈希 |
| R12-07b | 安装 | MSI/EXE 安装器、安装/升级/卸载/多用户验收 | WiX/人工环境 | BLOCKED（安装器已构建） | `INSTALLER_BUILT` + 载荷验证；生命周期仍 NOT_VERIFIED |
| R12-07c | 安装 | RC 合成业务数据持久化（seed→GUI 启动→重启→stats/check） | R12-07a | DONE | 145 账单重启一致、quick_check 通过 |
| R12-07d | 安装 | 候选来源核对：源码一致、jar 哈希、启动类、运行时、依赖、219 项哈希 | R12-07a | DONE | `RC_PROVENANCE_VERIFIED`，报告 R12_RC_PROVENANCE_REPORT.md |
| R12-07e | 安装 | app-image 安装/使用/卸载/重装生命周期预演；MSI 构建脚本就绪 | R12-07a | DONE（MSI BLOCKED） | `APP_IMAGE_LIFECYCLE_TESTED`；145 账单保留；多用户 NOT_VERIFIED |
| R12-07f | 安装 | 重建 RC（自描述 MANIFEST）+ 来源/持久化/运行时/生命周期复核 | R12-07d/e | DONE | sourceCommit 7ba77b8；四项证据全过；MSI 仍 BLOCKED |
| R12-07g | 安装 | 候选级备份/损坏拒绝/恢复/体检（合成数据、CLI） | R12-07f | DONE | `CANDIDATE_BACKUP_RESTORE_TESTED`；损坏备份 exit 2，账本不变 |
| R12-07h | 安装 | 本地 WiX 3.14.1 + per-machine MSI 构建 + 载荷/哈希/GUI 提取验证 | R12-07f | DONE（生命周期 BLOCKED） | MSI `e8184a02…`；载荷 jar 一致；安装/升级/卸载需管理员环境 |
| R12-07i | 安装 | 便携 ZIP（含用户指南）+ 解压 jar/GUI 验证 | R12-07f | DONE | ZIP 74,686,778 bytes；187 entries；解压 GUI PASS |
| R12-07j | 安装 | 便携 ZIP 双部署验收：登录/seed/重启/备份恢复/数据隔离 | R12-07i | DONE | A 145 账单；B 0 账单；DB 哈希不同；真实账本元数据不变 |
| R12-08 | 文档 | 候选使用、备份恢复、更新卸载、故障排查与限制说明 | R12-07f | DONE | CANDIDATE_USER_GUIDE.md；明确非正式发行 |
| R12-09 | 文档 | 候选发行说明、风险登记、依赖图与依赖评审校正 | R12-07g | DONE | CANDIDATE_RELEASE_NOTES.md；RK-01/02 CLOSED、RK-09 新登记 |
| R12-10 | UI | 正式 JavaFX 桌面 E2E（采购/销售/退货/质量/退款/核销/原生保存/视觉矩阵/1 万行） | 正式 Billing | DONE | 19 个用例全部执行（18 主运行 + 原生保存 1）、0 fail、0 skip；272+ 截图 |
| GATE-01 | Gate0 | G0-1 原始证据、工具修复方案、补偿控制与局限 | 无 | DONE（准备） | GATE0_UNBLOCK_PACKAGE.md；R7 控制组通过；G0-1 仍 BLOCKED |
| GATE-02 | Gate0 | G0-2 管理员助手、准确类/方法/命令/判定 | 无 | DONE（**PASS**） | G02_SYMLINK_ADMIN_RUNBOOK.md；管理员实测 2/0/0/0；`Accept-G02Evidence.ps1` → `G02_PASS`；证据 `evidence/gate0/g02-pass-20261113-1907/` |
| GATE-03 | 安装 | WiX 3.14.1 本地 ZIP 方案与 MSI 生命周期矩阵 | 无 | DONE（准备） | WIX_LOCAL_INSTALL_AND_MSI_PLAN.md |
| GATE-04 | 迁移 | 真实 MDB 只读隔离副本授权包 | 无 | DONE（准备） | MDB_READ_ONLY_AUTHORIZATION_PACK.md |
| GATE-05 | 决策 | D-05～D-11 原始定义与选项/审批格式 | 无 | DONE（准备） | D05_D11_DECISION_SHEET.md |
| GATE-06 | 环境 | 双 Windows 用户与真实 DPI 验收计划 | 无 | DONE（准备） | MULTIUSER_DPI_TEST_PLAN.md |
| GATE-07 | 集成 | Gate0 PASS 后正式集成顺序、权限/回滚/验收 | 无 | DONE（准备） | GATE0_POST_APPROVAL_INTEGRATION_PLAN.md |
| GATE-08 | Gate0 | 最小 Java 跨文件 callEdges 复现与封印扫描对照 | 无 | DONE（准备） | G0-1_MINIMAL_JAVA_CALLGRAPH_REPRO.md；内部边 3 条，sealed pathAnalysis=0 |
| GATE-09 | Gate0 | G0-2 原始结果接收脚本（拒绝 skip；强制 RunLog/特权/2-0-0-0） | 无 | DONE（准备 + 实战） | 接收器支持 `-RunLog` + `-MavenLog`；管理员原始证据 `G02_PASS`；非管理员仍 `G02_REJECTED` |
| GATE-10 | 安装 | MSI 干净环境预检（管理员/真实账本/旧安装） | 无 | DONE（准备） | Test-RcMsiEnvironment.ps1；本机 NOT_READY |
| GATE-11 | Gate0 | G0-1 分析链路丢失点定位：封印投影 vs Java 调用图；IR enforce 对照与最小复现 | 无 | DONE（准备；G0-1 仍 BLOCKED） | G0-1_PIPELINE_LOSS_ANALYSIS.md；21 symbols/23 edges vs pathAnalysis=0；enforce sink 2 high / 安全对照 0；Repro-G01-JavaFlow.ps1 通过 |
| GATE-12 | Gate0 | 供应商级缺陷报告（最小样例/正负例/封印缺口/ENOBUFS/修复边界/问题清单） | GATE-11 | DONE（准备；未提交） | MIMOSA_G0-1_SUPPLIER_DEFECT_REPORT.md；无授权渠道，未声称已提交 |
| GATE-13 | Gate0 | 隔离工程安全控制套件（IR enforce/参数绑定/敏感读/成本导出/隔离/撤权/路径/备份/变更审查） | GATE-11 | DONE（隔离验证） | `ISOLATED_ENGINEERING_CONTROLS_VERIFIED`；22+42 tests 0 skip；G0-2 24/2 skip；非 G0_PASS |
| GATE-14 | Gate0 | 两个扫描问题分离记录（输出体积/ENOBUFS vs 封印路径覆盖） | GATE-12/13 | DONE（准备） | G0-1_TWO_ISSUES_SEPARATION.md；A OPEN、B BLOCKED |
| R12-03d | 财务口径 | D-11 双口径隔离业务服务：只读端口、generate/preview/CSV、错误路径 | R12-03c | DONE（隔离） | ReceivableAgingService.java；3 项测试；不接正式数据库 |
| GATE-15 | Gate0 | 独立于 Mimosa 的安全验收方案：本地规则、SQL 检查、提交门禁、依赖清单/OSV、动态安全套件、提案 | GATE-14 | DONE（方向已批；Hook 替换待批） | GATE0_SECURITY_ACCEPTANCE_REFACTOR_PROPOSAL.md；SECURITY_ACCEPTANCE_VERIFIED；OSV 28/0/0；真实 hook 未替换 |
| GATE-16 | Gate0 | 新方案正反例：SQL/命令/MD5、跨文件、符号链接、工具故障、身份/越权/隔离/撤权/路径/备份 | GATE-15 | DONE（隔离） | 现代 22 + 正式 119；semgrep 3/0；gate controls；依赖 32/30 未知 + OSV 28/0/0 |
| GATE-17 | Gate0 | Hook 替换验证与正式安装（临时仓库 + 真实仓库） | GATE-16 | DONE（已安装） | `HOOK_REPLACEMENT_INSTALL_RECORD.md`；`HOOK_REPLACEMENT_CONTROLS_VERIFIED`；新 `3d0098ac...`，旧 `373de4fe...` 双备份；首次提交 `7070d16` BSG_OK |
| GATE-18 | Gate0 | Gate 0 V2 标准：状态矩阵/正式准入条件/残余风险/取代 Mimosa 路径 | GATE-17 | DONE（标准；G0V2-10 VERIFIED） | `GATE0_SECURITY_ACCEPTANCE_STANDARD_V2.md` |
| R12-07k | 安装 | 便携版同版本替换（升级形状）、导出冒烟、中文/空格路径、损坏实时库失败关闭、配置损坏失败关闭/恢复 | R12-07j | DONE（扩展验收） | `PORTABLE_DEPLOYMENT_VERIFIED` 扩展：A2 GUI/check/backup，145 账单；导出 144 行/BOM/表头；中文/空格路径 GUI/PASS；损坏实时库 exit 2 文件保留、恢复 145；坏 data.dir exit 5；真实版本升级 NOT_VERIFIED |
| R12-07l | 期初 | 期初建账计划/校验：现金、应收、应付、库存、权益平衡、重复/负数/日期、预览 | R12-06 范围分析 | DONE（隔离计划） | OpeningBalancePlan.java；7 项测试 |
| R12-07m | 期初 | 期初建账受权写入：OPENING_BALANCE 单据、库存流水、成本池/层/分录、应收/应付子账、资金转入、审计/幂等/防重复 | R12-07l | `ISOLATED_VERIFIED` | TradeOpeningBalanceService.java；合成 SQLite 测试（含期初后采购/销售/收款闭环）；总账凭证映射/冲销流程见 R12-07n/o |
| R12-07n | 期初 | 期初总账凭证映射：库存 Dr1201/Cr3001、应收 Dr1101/Cr3001、应付 Dr3001/Cr2001、资金 Dr1001或1002/Cr3001；每张期初单据/转账一张已过账平衡凭证，分录带往来/资金/仓维度，与源单据同业务事件可追溯 | R12-07m | `ISOLATED_VERIFIED` | TradeVoucherService.createOrPostOpeningVoucher；期初服务四类开证；测试含凭证存在/平衡/追溯/科目余额/试算平衡/幂等不重复 |
| R12-07o | 期初 | 期初冲销与重新初始化：单据 VOIDED、冲销凭证借贷互换并置原凭证 REVERSED、库存/成本池/成本层还原、应收/应付 VOID、资金补偿转账+原转账 VOID；下游保护（期初后业务单据/收付款/非期初转账拒绝）；冲销后同日可重新建账；幂等重放稳定 | R12-07n | `ISOLATED_VERIFIED` | TradeOpeningBalanceService.reverse；TradeVoucherService.createOrPostOpeningReversalVoucher；9 项期初测试（含防重复冲销、下游保护、重放稳定、重新建账） |
| R12-07p | 期初 | JavaFX 正式期初界面：工作台「期初建账」Tab + 期初建账对话框（库存/应收/应付/资金行编辑、权益账户、备注）+ 期初冲销对话框（原因必填）；全部写入经 Service 权限校验 | R12-07o | `ISOLATED_VERIFIED` | TradeActionDialogs.openingBalance/reverseOpening；TradeWorkbenchController.openingView；trade_workbench.fxml 新 Tab；TradeGuiE2ETest#openingBalanceLoopThroughRealWindows 真实窗口闭环 |
| GATE-05b | 决策 | D-08～D-11 集中确认表（公式/案例/默认行为） | 无 | DONE（准备） | D08_D11_CONFIRMATION.md；政策仍待批 |
| V2-01 | 统一报表 | 阶段一审计（映射表+GAP-1..5）+ GAP-1 COST 门禁 fail-closed + GAP-3 Gateway 状态 + GAP-4 应付账龄 + GAP-2/5 报表中心商贸 4 Tab | R12-07p | DONE（ISOLATED_VERIFIED） | `UNIFIED_REPORT_AUDIT_V2.md`；正式 1316/0/0/22 + 集成 150/0/0；GUI E2E 含统一入口断言 |
| V2-02 | 发行 | ZIP 候选重建自最新 HEAD（1b11876）：APP_IMAGE_BUILT+PORTABLE_ARCHIVE_BUILT+RC_PROVENANCE_VERIFIED+探针 10/10 | V2-01 | DONE（隔离验收） | `V2_ZIP_CANDIDATE_REPORT.md`；`evidence/v2-zip-candidate/` |
| V2-03 | 发行 | 双部署隔离验收（A/B/损坏/坏配置/恢复/中文空格路径） | V2-02 | DONE | `PORTABLE_DEPLOYMENT_VERIFIED`；`PORTABLE_ACCEPTANCE.txt` |
| V3.1-D1 | 恢复 | 存储故障注入（真实 ACL 拒绝/新连接写失败/导出拒绝：无半成品、账本一致、重试成功）+ 真实产品缺陷修复（DataSafetyViewModel 后台线程改 FX）+ UI 备份/恢复真实窗口 E2E | V2-03 | DONE | StorageFaultInjectionTest 3/0/0/0；dataSafetyBackupRestoreThroughRealWindows 1/0/0；缺陷修复见 6096dd8 |
| V3.1-D2 | 不变量 | 空账本不变量：空态查询全零、期初→重启持久化→冲销归零→重建完整 | V2-03 | DONE | EmptyLedgerInvariantsTest 3/0/0/0（32f4889） |
| V3.1-D3 | 溯源 | 凭证穿透服务（DOCUMENT/FUND_TRANSFER/OPERATION_EVENT + 冲销双向链 + 孤儿诚实呈现 + BROWSE 门禁）+ UI 溯源钻取 | V2-03 | DONE | TradeVoucherTraceServiceTest 3/0/0/0（6c609a6）；报表中心凭证 Tab 溯源按钮 |
| V3.1-D4 | 发行 | 字节级可重现构建：JAR（outputTimestamp 双 clean 构建一致）+ app-image（双实例 diff=0）+ ZIP（mtime 归一 + .NET ZipFile，双构建一致） | V2-02 | DONE（JAR/ZIP/镜像全可重现） | pom.xml + Build-RcPortable.ps1（1291d45） |
| V3.3-13 | Gate0 | CVE 持续治理：失败关闭包装器 + 周计划任务 + 首跑 + 报告（Skip 语义修复） | V3.2 审计 N-01 | DONE（本地机制） | f00965c/77c2c91；`CVE_GOVERNANCE_REPORT.md`；真实周触发 CONFIGURED_NOT_YET_OBSERVED |
| V3.3-19 | Gate0 | 门禁非 Java 扩展：staged ps1/fxml/sql/yml/json/cmd/bat 规则 + 控制用例 | V3.2 审计 N-03/N-04 | DONE | d737e29；控制套件 15/15 |
| V3.3-17 | Gate0 | 证据链式封印：追加式 SHA-256 账本 + 自测 + 证据树两轮封印 | V3.2 审计 N-03 | DONE | ca25821；head `647704a9…`→`5a5d8287…` |
| V3.3-15 | Gate0 | 多用户/DPI 验收计划+脚本+Seed 干跑 | V3.2 审计 N-02 | PLAN_READY / EXECUTION_BLOCKED | 0980b99；待第二 Windows 用户环境 |
| V3.3-M | Gate0 | 标准符合性矩阵（20 控制+§4 对齐）与 25 数据集就绪矩阵 | 各前置 | DONE | 2e7085a / 1f22f0b |
| V3.3-B1 | Gate0 | B1 申请 v2 + 独立审计 V2（EV-12/N-01..05 逐项处置） | 上列全部 | DONE（READY_WITH_CONDITIONS） | 2efbd3f；剩余条件=Q1–Q5 待用户 |
| R13–R20 | 后续 | UI 正式化→报表（25 数据集正式适配，Gate 0 后）→智能库存→财务→迁移→安装→验收→发布 | 各阶段 | TODO | 见依赖图；V2-01 已完成统一入口与正式服务层 |

## 本轮进展（2026-11-13）

- G0-2：管理员真实执行 `2 tests / 0 skipped / 0 failures / 0 errors`，
  `Accept-G02Evidence.ps1` 复核原始 Surefire + 助手摘要 + Maven 日志 →
  `G02_PASS`；证据 `evidence/gate0/g02-pass-20261113-1907/`。
- G0-1：仍 **BLOCKED**；A（Git gate ENOBUFS）OPEN、B（封印 Java 路径覆盖）
  BLOCKED，供应商报告已备未提交，隔离控制 `ISOLATED_ENGINEERING_CONTROLS_VERIFIED`
  不等于 G0_PASS。
- 真实 MDB 解码仍 BLOCKED（需获准隔离副本）；MSI 生命周期仍 NOT_VERIFIED。
- 新安全验收方案 `SECURITY_ACCEPTANCE_VERIFIED`（现代 22 + 正式 119，真实 hook 未替换）；
  G0-1 仍 BLOCKED，D-12 提案待批。

| V341-01 | 安全 | G0V2-14 双层污点覆盖+例外治理+全库证据 | — | DONE | 40 sink 用例矩阵；全库 625 文件；门禁 22/22；`G0V2-14_TAINT_COVERAGE_REPORT.md`；9c4f6f5 |
| V341-02 | 发行 | G0V2-18 许可证审计+声明文件+候选重建 | — | PARTIAL（依赖面 DONE；Q6/Q7 待用户） | 32/32 许可；notices 随 ZIP；双部署验收；`LICENSE_COMPLIANCE_AUDIT.md`；9d149d2/f8bdec3 |
| V341-03 | 安全 | G0V2-20 三条历史 open findings 逐项复核+回归 | — | DONE（ledger 仍 open，G0-1 BLOCKED 保留） | `G0V2-20_HISTORICAL_FINDINGS_REVIEW.md`；29/0/0/0；a929d60 |
| V341-04 | 安全 | G0V2-13 CVE 例外门禁+三路径+真实复扫 | — | DONE（周期触发待明晨） | 10/10；clean/vuln/approved；25/0/0；c71e205 |
| V341-05 | 验收 | G0V2-15 环境复核+沙箱 Seed | — | BLOCKED（无第二用户凭据/实机 DPI） | 计划 §5；evidence/g0v2-15；0839a17 |
| V341-06 | 安全 | G0V2-17 本轮证据入链 | — | DONE | 1712 项 head `06a2efdd…` |
| V341-07 | 工程 | 全域缺口登记（A–F） | — | DONE | `GATE0_FINAL_GAP_REGISTER.md` |
| V341-08 | 业务 | 商贸财务完整性定向复核 | — | DONE | `V341_BUSINESS_INTEGRITY_REVIEW.md`；24+151 全绿 |
| V341-09 | 报表 | 25 数据集状态复核（A_READY 定义/D5） | — | DONE | 矩阵 §5；ReportGatewayTest 7/7 |
| V341-10 | 准入 | B1 V3 + 独立审计 V3 + 用户决策收敛 | — | IN_PROGRESS | Q1–Q8 |

| V4-01 | 报表 | P0：200 条截断/列位置猜聚合修复+全量语义 | — | DONE | 29 测试；`V4_REPORT_CORRECTNESS_ACCEPTANCE.md`；ee69923 |
| V4-02 | 集成 | 现代工作台↔正式服务矩阵 | — | DONE | `V4_MODERN_WORKSPACE_INTEGRATION_MATRIX.md` |
| V4-03 | 数据集 | 25 数据集隔离适配（19 正式 + 6 保守参数） | — | DONE（隔离） | `V4_DATASET_25_ACCEPTANCE_MATRIX.md`；f40f8c6 |
| V4-04 | UI | 现代数据集浏览器（真实 Stage 25 集） | — | DONE（dev） | `DatasetBrowserStageTest`；7db2719 |
| V4-05 | UI | 统一隔离入口（商贸 FXML+财务分析+25 集） | — | DONE（dev） | `V4_UNIFIED_GUI_E2E_REPORT.md`；08fd3f0 |
| V4-06 | 发行 | Temurin 21 运行时切换+ZIP 重建+双部署 | — | DONE | `V4_PORTABLE_RELEASE_ACCEPTANCE.md`；0fe23ba |
| V4-07 | 智能库存 | 正式历史/在途/供应商+固定保守参数；6 集 | — | DONE（隔离，非生产决策） | `V4_SMART_INVENTORY_ACCEPTANCE.md` |
| V4-08 | 准入 | 最终差距登记/B1 V4/审计 V4/用户决策 Q1–Q10 | IN_PROGRESS | 收口中 |

| V41-01 | 架构 | 正式架构整合审计 + 可复用 FormalWorkspaceView | — | DONE（dev，正式载荷未改） | `V41_APPLICATION_INTEGRATION_AUDIT.md`；UnifiedIsolatedStageTest |
| V45-01 | 数据集 | 25 集导出/筛选/大数据逐项验收 | — | PARTIAL（导出 25 ✅；筛选 25/大数据 sales-orders；其余见矩阵） | `V45_DATASET_FULL_ACCEPTANCE_MATRIX.md`；适配器 13 测试 |
| V47-01 | 智能库存 | DecisionParameters 结构化（临时参数/版本/来源/生效日） | — | DONE（非生产） | 参数测试；`V4.7 V4_SMART_INVENTORY_ACCEPTANCE.md` |
| V46-01 | 报表 | 多字段排序：SortSpec/方向/空值/稳定序/旧方案迁移/拒绝非法与重复 | — | DONE | ReportMultiSortTest 15/0/0/0；`V46_REPORT_DATASET_QUALITY_ACCEPTANCE.md`；提交 d661c66 |
| V46-02 | 数据集 | 六空集业务夹具（收付款/核销/未分配/异常/调拨/预测误差）+ 逐集完整管线 | V46-01 | DONE（六项 N/A→VERIFIED） | FormalIsolatedDatasetQualityTest 7/0/0/0；V45 矩阵修订 |
| V46-03 | 数据集 | 大数据量与导出内容（1005 行 21 页/值级/隐藏列/CSV 契约） | V46-01 | DONE | 1005 行逐行一致；`settlementAmountsMatchFormalRepositoryExactly` |
| V46-04 | UI/打印 | 设计器多字段排序 UI + 真实 Stage E2E + 打印现状复核 | V46-01 | DONE（实机打印 BLOCKED） | ShowcaseStageTest 6/0/0/0（含 2 处 UI 缺陷修复）；`V46_REPORT_PRINT_ACCEPTANCE.md` |
| V47-01 | 引擎 | 数据质量/参数治理/安全库存/补货/预测/异常/健康/调拨/追溯（纯 JDK 增量） | V46 | DONE | DecisionEnginesTest 37/0/0/0；提交 157fe80 |
| V47-02 | 正式侧 | FormalDecisionInputs 事实构建器 + DecisionCenterService（快照/追溯/采纳→采购草稿） | V47-01 | DONE | FormalDecisionCenterTest 10/0/0/0（A–H） |
| V47-03 | GUI | DecisionCenterView 决策中心 + FormalWorkspaceView 第 4 Tab | V47-02 | DONE | DecisionCenterStageTest 2/0/0/0 |
| V48-01 | 架构 | 启动链审计 + UnifiedProductShell 统一产品壳（隔离候选） | V47-03 | DONE | UnifiedProductShellStageTest 3/0/0/0；`V48_UNIFIED_ARCHITECTURE_ACCEPTANCE.md` |
| V48-02 | 集成 | 跨模块一致性/重启持久化/撤权即时生效 | V48-01 | DONE | 壳 3 测试 + 场景 H；`V48_CROSS_MODULE_CONSISTENCY.md` |
| V48-03 | 交付 | V48 文档组（架构/权限/跨模块/UI/GUI/候选/差距）+ 全 reactor 322/0/0/0 | V48-02 | DONE | `V48_*.md` |

| V49-01 | 验收 | P0/P1 全业务链 + 独立金向量 + 退货/冲销/重启 + 期初冲销重建 | V4.8 | DONE | `FormalFullChainAcceptanceTest` 3/0/0/0；`V49_FINANCIAL_INVARIANT_REPORT.md` |
| V49-02 | 验收 | P2 并发/重复提交/事务（不超卖、不重复应收应付库存凭证、核销不超额） | V49-01 | DONE | `ConcurrencySafetyAcceptanceTest` 3/0/0/0；`V49_CONCURRENCY_ACCEPTANCE.md` |
| V49-03 | 验收/修复 | P3 权限矩阵 + 聚合前过滤；修复 D49-01 适配器无会话读取 | V49-01 | DONE（缺陷已修） | `PermissionMatrixAcceptanceTest` 3/0/0/0；`V49_SECURITY_AUTHORIZATION_REPORT.md` |
| V49-04 | 验收 | P4 报表 200/201/500/1005 边界 + 多字段排序 + 导出 | V46 | DONE | `ReportBoundaryAcceptanceTest` 1/0/0/0 |
| V49-05 | 验收 | P5 智能库存回归 + 计算不自动下单 + 采纳仅草稿 | V47 | DONE | `FormalDecisionCenterTest` 11/0/0/0（新增 1） |
| V49-06 | 验收 | P6 故障注入/恢复（损坏库/无效根/busy/损坏备份/错误确认/恢复重启） | V49-01 | DONE | `FaultInjectionRecoveryTest` 4/0/0/0；`V49_FAULT_INJECTION_REPORT.md` |
| V49-07 | 验收/修复 | P7 真实 Stage 全流程 + 导出/决策/安全页/重启；修复 D49-02 退出竞态 | V4.8 | DONE | `UnifiedProductShellStageTest` 4/0/0/0；`V49_GUI_E2E_REPORT.md` |
| V49-08 | 验收 | P8 性能/100 轮稳定性实测 | V49-01 | DONE（短时；长时 NOT_VERIFIED） | 查询 18ms/导出 8ms/决策 62ms/备份 59ms；0MB/线程 5→5 |
| V49-09 | 交付 | V49 文档 8 份 + 全 reactor 339/0/0/0 + 缺陷登记 | V49-01..08 | DONE | `V49_*.md`；`V49_FINAL_DEFECT_REGISTER.md` |
| V50-01 | 发行 | 当前 HEAD 重建便携候选 + 两次独立构建 + 来源核对 | V49-09 | DONE | ZIP `21386f6b…`、JAR `92e3a831…`、`RC_PROVENANCE_VERIFIED` |
| V50-02 | 发行 | 双部署/恢复/损坏拒绝/中文空格路径 | V50-01 | DONE | `PORTABLE_DEPLOYMENT_VERIFIED`、`PORTABLE_UNICODE_PATH_VERIFIED` |
| V50-03 | 合规 | 许可证/运行时/素材审计 + 安全门禁复核 | V50-01 | DONE（素材 REVIEW_REQUIRED） | 32/32 依赖、Temurin OK、13 PNG 待 Q7；BSG/G0V2-14/OSV PASS |
| V50-04 | 交付 | V50 文档组（门禁矩阵/来源/升级/备份/Windows/许可/手册/风险/审批/报告） | V50-01..03 | DONE | `V50_*.md` |
| V50-05 | 审批 | A–E 分项最终批准 | V50-04 | WAITING_USER_APPROVAL | `V50_FINAL_RELEASE_APPROVAL_REQUEST.md` |

| V51-01 | 审计 | 候选真实性：ZIP/JAR/运行时/Schema/启动冒烟/来源 | V50 | DONE | `V51_RELEASE_CANDIDATE_TRUTH_REPORT.md`；ZIP `e32d7e87…`；JAR `92e3a831…` |
| V51-02 | 审计 | 现代工作台是否入正式载荷（十问逐项） | V51-01 | DONE（结论：否） | `V51_MODERN_WORKSPACE_INTEGRATION_AUDIT.md`；JAR 现代类 0 |
| V51-03 | 审计 | 25 数据集/智能库存边界与 Q9 建议 | V51-01 | DONE | `V51_DATASET_AND_INVENTORY_AUDIT.md` |
| V51-04 | 审计/修复 | 交付包用户指南与 GUI 不一致 → 重写并重建候选 | V51-01 | DONE | `CANDIDATE_USER_GUIDE.md`；ZIP `e32d7e87…` 两次一致 |
| V51-05 | 审计 | 恢复中断窗口复现 + 人工恢复验证 | V51-01 | DONE（P2 记录/缓解） | `FaultInjectionRecoveryTest` 5/0/0/0；`V51_BACKUP_RECOVERY_RISK_REVIEW.md` |
| V51-06 | 审计 | 素材/许可证/外部阻塞/最终决策/就绪结论 | V51-01..05 | DONE | `V51_ASSET_LICENSE_FINAL_REVIEW.md`、`V51_EXTERNAL_BLOCKER_MATRIX.md`、`V51_FINAL_USER_DECISION_MATRIX.md`、`V51_FINAL_RELEASE_READINESS.md` |

| V60-01 | 恢复 | 持久化恢复状态机 + staging + 启动守卫（禁止空账本） | V51 | DONE | `RestoreState`/`RestoreRecoveryGuard`/`RestoreService`；守卫测试 8/0 |
| V60-02 | 集成 | 现代工作台/25 数据集/决策中心进入正式 JAR 与导航 | V60-01 | DONE | 正式 JAR 17 现代类 + 2 FXML；`NavItem.DATASETS/INVENTORY_AI`；现代测试 4/0 |
| V60-03 | 数据集 | 25 集正式上下文全量 run/export + CSV 写导出目录 | V60-02 | DONE | `ModernWorkspaceIntegrationTest`；导出测试 |
| V60-04 | 智能库存 | 正式页面 + 临时参数 + 采纳仅草稿 | V60-02 | DONE | 页面冒烟；A–H 11/0 |
| V60-05 | 打印 | 真实 A4 多页报表经 Microsoft Print to PDF 输出 | V51 | DONE | `PrintToPdfAcceptanceTest` 1/0；5 页 PDF |
| V60-06 | 素材 | Q7 用户确认 ChatGPT 生成；更新登记/审计 | V51 | DONE | `ASSET_PROVENANCE` `USER_CONFIRMED_AI_GENERATED`；LicenseAudit ASSETS OK |
| V60-07 | 发行 | 可重现 2.1.0 现代依赖 + 最终 ZIP 两次一致 + 双部署/Unicode | V60-02..06 | DONE | ZIP `468add90…`、JAR `d247724e…`；206 项；`RC_PROVENANCE_VERIFIED` |
| V60-08 | 回归 | 正式全量 1342/0/0/23 + 现代 reactor 340/0/0/0 | V60-01..07 | DONE | `build/v60-final-formal.log`、`build/v60-reactor.log` |
| V60-09 | 安全 | BSG/taint/OSV/许可证/CVE 例外门禁 | V60-07 | DONE（G0-1/R7 保持阻断） | 37/37 许可 OK；OSV 0；BSG controls PASS |
| V60-10 | 交付 | V6 差距表/交付报告/决策状态/主控同步 | V60-01..09 | DONE | `V6_FINAL_GAP_TABLE.md`、`V6_FINAL_DELIVERY_REPORT.md` |

| V61-01 | 审计 | 基线独立核对（Git/ZIP/JAR/证据/台账） | V60 | DONE | `V61_BASELINE_AUDIT.md` |
| V61-02 | 审计 | ZIP 独立真实性（结构/无测试凭据/JAR/页面冒烟） | V61-01 | DONE（登录后点击链 PARTIAL） | `V61_ZIP_INDEPENDENT_AUDIT.md` |
| V61-03 | 审计 | 25 数据集逐集全管线 | V61-01 | DONE | 25/25 full pipeline；质量 8/0；`V61_DATASET_25_INDEPENDENT_AUDIT.md` |
| V61-04 | 审计 | 家庭财务/商贸/凭证金向量 | V61-01 | DONE | 101 + 46 + 6；`V61_FINANCIAL_TRADE_INTEGRITY_AUDIT.md` |
| V61-05 | 审计/修复 | 权限/会话/注入/路径；修复撤权旧成本与迟到结果 | V61-01 | DONE | 106 安全测试；F-V61-01/05；`V61_SECURITY_INDEPENDENT_AUDIT.md` |
| V61-06 | 审计 | 恢复状态机 12 项故障矩阵 | V61-01 | DONE | `V61_RECOVERY_DISASTER_AUDIT.md` |
| V61-07 | 审计 | 失败注入/异常退出 | V61-01 | PARTIAL | `V61_FAILURE_INJECTION_AUDIT.md`；磁盘满/WAL NOT_VERIFIED |
| V61-08 | 审计 | 1h/3h 稳定性 | V61-01 | 1h DONE；3h NOT_VERIFIED | 57 844 轮；`V61_STABILITY_1H_3H_REPORT.md` |
| V61-09 | 审计/修复 | UI/UX、数据集分组、撤权；手册一致性 | V61-01 | DONE（多 DPI/像素 PARTIAL） | `V61_UI_UX_ACCEPTANCE_REPORT.md`、`V61_USER_GUIDE_AUDIT.md` |
| V61-10 | 发行 | 修复后重建两次一致 + 来源/双部署/Unicode/许可/页面冒烟（历史候选） | V61-02..09 | DONE | ZIP `b505f475…`、JAR `1db8b956…`、source `57da5be` |
| V61-11 | 交付 | 14 份 V6.1 文档 + 人工验收计划 + 主控同步 | V61-01..10 | DONE | `V61_FINAL_DELIVERY_REPORT.md`、`V61_MANUAL_ACCEPTANCE_PLAN.md` |
| V61-12 | 可用性补丁 | 字号 150/175/200%；登录/错误/确认/编辑/商贸弹窗随字号放大；小屏/高 DPI 登录窗口自适应；库存权限保存前自动 PIN 验证；监听器异常隔离 | V61-11 + 用户反馈 | DONE | 正式全量 1350/0/0/23；ZIP `465a1d77…`、JAR `b4d3a7a9…`、source `5e9ce93`；`V61_UI_UX_ACCEPTANCE_REPORT.md` |
