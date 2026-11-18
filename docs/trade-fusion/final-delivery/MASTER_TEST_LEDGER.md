# 测试台账

| 构建 | 命令 | 最近结果 | 日期 |
|---|---|---|---|
| 正式 | `mvn -B clean verify` | 1297 / 1276 pass / 0 fail / 0 error / 21 skip / BUILD SUCCESS | 2026-11-11 |
| V1 期初 | `mvn -o test`（全量） | 1306 / 0 fail / 0 error / 21 skip / BUILD SUCCESS（5:34，`evidence/v1-opening-gui/logs/FULL_REGRESSION_1306_PASS.txt`） | 2026-11-14 |
| V1 期初 GUI | `BILLING_P4_R2_GUI_DIR=…/v1-opening-gui/screenshots mvn -o -Dtest=TradeGuiE2ETest#openingBalanceLoopThroughRealWindows test` | 1 / 0 fail / 0 error；真实窗口建账→总账断言→冲销归零→重新建账；4 张截图（`evidence/v1-opening-gui/`） | 2026-11-14 |
| D-11 正式账龄 | `mvn -o -Dtest=TradeReceivableAgingServiceTest test` | 3 / 0 fail / 0 error；双口径金向量（全桶覆盖、缺到期日单列、权限/截止日负例）+ CSV 与已批政策格式逐字节可比 | 2026-11-14 |
| D-11 金向量对账 | `mvn -o -q -f p5-modern/pom.xml -pl billing-integration -Dtest=TradeAgingGoldenVectorTest test` | 2 / 0 fail / 0 error；正式实现与已批政策实现逐桶一致 | 2026-11-14 |
| D-11 双回归 | 正式 `mvn -o test` + 集成 `mvn -o -f p5-modern/pom.xml -pl billing-integration test` | 正式 1309 / 0 / 0 / 22 skip BUILD SUCCESS；集成 145 / 0 / 0（`evidence/v1-opening-gui/logs/AGING_DUAL_REGRESSION.txt`） | 2026-11-14 |
| D-08/09/10 正式毛利 | `mvn -o -Dtest=TradeGrossProfitServiceTest test` | 4 / 0 fail / 0 error；1 月/2 月金向量、D-08=A 退货负向恢复（5001 贷方）、空期间、负例 | 2026-11-14 |
| D-08/09/10 金向量对账 | `mvn -o -q -f p5-modern/pom.xml -pl billing-integration -Dtest=TradeProfitGoldenVectorTest test` | 4 / 0 fail / 0 error；`grossProfit`/`inventoryTurnover` 与正式 GL 取数逐项一致 | 2026-11-14 |
| 毛利双回归 | 正式 `mvn -o test` + 集成 `-pl billing-integration test` | 正式 1314 / 0 / 0 / 22 skip BUILD SUCCESS；集成 149 / 0 / 0（`evidence/v1-opening-gui/run-logs/PROFIT_DUAL_REGRESSION.txt`） | 2026-11-14 |
| 原型 | `P5_PROTOTYPE_STAGE=true mvn -o -B -f p5-prototype/pom.xml verify` | 46 / 46 | 2026-11-11 |
| R11 模块 | `mvn -o -B -f p5-modern/pom.xml verify` | 26 / 26（UI Kit 2 + 集成 24） | 2026-11-11 |
| 资产 | `node tools/trade/R8AssetAudit.mjs` | 6/6、112/112、31/31 | 2026-11-11 |

| 正式全量（2026-11-13） | `mvn -B clean verify` | 1297 / 0 fail / 0 error / 21 skip / BUILD SUCCESS（5:35） | 2026-11-13 |
| R12-04 | `mvn -o -B -f p5-modern/pom.xml -pl billing-integration -am test` | 集成 54/54（凭证负例 6 项） | 2026-11-12 |
| R12-01d | `P5_PROTOTYPE_STAGE=true mvn -o -B -f p5-modern/pom.xml verify` | 集成 39 / 原型 48 全过 | 2026-11-12 |
| R12-01c | `P5_PROTOTYPE_STAGE=true mvn -o -B -f p5-modern/pom.xml verify` + `mvn -B clean verify` | 集成 38 / 原型 48 / 正式 1297 全过 | 2026-11-12 |
| R12-01a reactor | `P5_PROTOTYPE_STAGE=true mvn -o -B -f p5-modern/pom.xml verify` | 集成 31 / 原型 48 / 共享 11 / UI Kit 2 全过 | 2026-11-12 |
| R12-02b reactor | `P5_PROTOTYPE_STAGE=true mvn -o -B -f p5-modern/pom.xml verify` | UI Kit 2 / 共享 11 / 集成 26 / 原型 48 全过 | 2026-11-12 |
| R12-06b | `mvn -o -B -f p5-modern/pom.xml -pl billing-integration test` | 集成 88 / 0 fail / 0 error / 0 skip；含 LegacyMdbReaderTest 8 项、MigrationPreviewTest 1 项 | 2026-11-13 |
| R12-07d | `powershell -File tools/release/Verify-RcProvenance.ps1` | exit 0；`RC_PROVENANCE_VERIFIED`；219 哈希 0 失败；正式源码 UNCHANGED | 2026-11-13 |
| R12-07e | `powershell -File tools/release/Test-RcAppImageLifecycle.ps1` | exit 0；`APP_IMAGE_LIFECYCLE_TESTED`；145 账单保留；GUI 两次 PASS | 2026-11-13 |
| R12-07b 探测 | `powershell -File tools/release/Build-RcInstaller.ps1` | exit 2；`installerStatus=BLOCKED`（WiX 未安装）；未改系统 | 2026-11-13 |
| R12-06d | `mvn -o -B -f p5-modern/pom.xml -pl billing-integration test` | 集成 89 / 0 fail / 0 error / 0 skip；迁移预演 Stage 2 项 | 2026-11-13 |
| R12-06g | `mvn -o -B -f p5-modern/pom.xml -pl billing-integration test -Dtest=MigrationPreviewTest` | 3/3 通过；映射状态表加载；集成 100 全过 | 2026-11-13 |
| R12-06h | `mvn -o -B -f p5-modern/pom.xml -pl billing-integration test` | 集成 101 / 0 fail / 0 error / 0 skip；重复库存/凭证号隔离 | 2026-11-13 |
| R12-04c | `mvn -o -B -f p5-modern/pom.xml -pl billing-integration test` | 集成 102 / 0 fail / 0 error / 0 skip；空模块撤权用例 | 2026-11-13 |
| R12-01f | `mvn -o -B -f p5-modern/pom.xml -pl billing-integration test` | 集成 107 / 0 fail / 0 error / 0 skip；25 导出 + CSV 转义/公式中和 | 2026-11-13 |
| R12-06i | `mvn -o -B -f p5-modern/pom.xml -pl billing-integration test` | 集成 108 / 0 fail / 0 error / 0 skip；编码去空白归一 | 2026-11-13 |
| 现代全 reactor（最终复跑） | `P5_PROTOTYPE_STAGE=true mvn -o -B -f p5-modern/pom.xml verify` | UI Kit 2 / 共享 11 / 集成 108 / 原型 48 = 169 全过 | 2026-11-13 |
| R12-10 桌面 E2E | `BILLING_P4_R2_GUI_DIR=build/gui-e2e mvn -o -Dtest=com.billing.ui.trade.TradeGuiE2ETest test` | 19 run / 18 pass / 0 fail / 1 skip（原生保存）/ 497s；272 截图 | 2026-11-13 |
| R12-10 原生保存 | `BILLING_P5_NATIVE_EXPORT_DIR=build/native-export mvn -o -Dtest='...#nativeInventorySaveThroughWindowsPicker' test` | 1 run / 1 pass / 0 fail / 0 skip；保存/取消/撤权/CSV 验证 | 2026-11-13 |
| 正式全量（GUI 启用） | `BILLING_P4_R2_GUI_DIR=build/gui-e2e-full BILLING_P5_NATIVE_EXPORT_DIR=build/native-export-full mvn -B clean verify` | 1297 / 0 fail / 0 error / **2 skip（仅符号链接）** / BUILD SUCCESS（14:13）；GUI 19/19 | 2026-11-13 |
| MSI 生命周期助手 | `powershell -File tools/release/Invoke-RcMsiLifecycle.ps1` | dry-run exit 0；检测到真实账本 `realLedgerPresent=True`，`-Run` 将拒绝安装 | 2026-11-13 |
| 现代全 reactor（复跑） | `P5_PROTOTYPE_STAGE=true mvn -o -B -f p5-modern/pom.xml verify` | UI Kit 2 / 共享 11 / 集成 101 / 原型 48 = 162 全过 | 2026-11-13 |
| R12-07f 构建 | `powershell -File tools/release/Build-RcCandidate.ps1 -SkipTests` | APP_IMAGE_BUILT；sourceCommit 7ba77b8；inputJarSha256 f97d886b… | 2026-11-13 |
| R12-07f 来源 | `powershell -File tools/release/Verify-RcProvenance.ps1` | exit 0；`RC_PROVENANCE_VERIFIED`；input hash PASS；219 项 0 失败 | 2026-11-13 |
| R12-07f 持久化 | `powershell -File tools/release/Test-RcPersistence.ps1` | exit 0；`CANDIDATE_PERSISTENCE_VERIFIED`；145 账单重启一致；check 通过 | 2026-11-13 |
| R12-07f 运行时 | `powershell -File tools/release/Verify-RcRuntime.ps1` | exit 0；两次 GUI 窗口 PASS；db 哈希保持 | 2026-11-13 |
| R12-07f 生命周期 | `powershell -File tools/release/Test-RcAppImageLifecycle.ps1` | exit 0；`APP_IMAGE_LIFECYCLE_TESTED`；145 账单卸载/重装保留 | 2026-11-13 |
| R12-03b | `mvn -o -B -f p5-modern/pom.xml -pl billing-integration test -Dtest=FinancePolicyScenarioTest` | 4/4 通过；跨期退货/毛利扣减/周转平均/账龄起算示例 | 2026-11-13 |
| 现代全 reactor | `P5_PROTOTYPE_STAGE=true mvn -o -B -f p5-modern/pom.xml verify` | UI Kit 2 / 共享 11 / 集成 93 / 原型 48 = 154 全过，0 fail / 0 error / 0 skip | 2026-11-13 |
| R12-04b | `mvn -o -B -f p5-modern/pom.xml -pl billing-integration test` | 集成 98 / 0 fail / 0 error / 0 skip；成本敏感数据集 run/export 网关拒绝；目录与映射一致 | 2026-11-13 |
| R12-06e | `mvn -o -B -f p5-modern/pom.xml -pl billing-integration test` | 集成 97 / 0 fail / 0 error / 0 skip；内容指纹、回滚标记、空单元格新用例 | 2026-11-13 |
| R12-06f | `mvn -f p5-modern/pom.xml -pl billing-integration test` | 集成 100 / 0 fail / 0 error / 0 skip；生成 Jet 4 库只读解码 + GUI 真实库预演 | 2026-11-13 |
| R12-07g | `powershell -File tools/release/Test-RcBackupRestore.ps1` | exit 0；`CANDIDATE_BACKUP_RESTORE_TESTED`；损坏备份拒绝、账本 145 不变、有效恢复通过 | 2026-11-13 |
| 现代全 reactor（复跑） | `P5_PROTOTYPE_STAGE=true mvn -o -B -f p5-modern/pom.xml verify` | UI Kit 2 / 共享 11 / 集成 100 / 原型 48 = 161 全过，0 fail / 0 error / 0 skip | 2026-11-13 |
| 正式全量（复跑） | `mvn -B clean verify` | 1297 / 0 fail / 0 error / 21 skip / BUILD SUCCESS（5:48） | 2026-11-13 |
| R12-07h MSI | `Build-RcInstaller.ps1`（本地 WiX 3.14.1） | `INSTALLER_BUILT`；MSI 76,111,461 bytes；sha256 e8184a02…；UpgradeCode 固定 | 2026-11-13 |
| R12-07h 载荷 | `Test-RcInstallerPayload.ps1 -StartGui` | `INSTALLER_PAYLOAD_VERIFIED`；jar 哈希一致；提取 GUI PASS | 2026-11-13 |
| R12-07i 便携 ZIP | `Build-RcPortable.ps1` + 解压启动 | `PORTABLE_ARCHIVE_BUILT`；187 entries；jar 一致；GUI PASS | 2026-11-13 |
| R12-07j 便携双部署 | `Test-RcPortableAcceptance.ps1` | `PORTABLE_DEPLOYMENT_VERIFIED`；A 145 账单/重启/备份恢复；B 0 账单独立 | 2026-11-13 |
| G0-1 最小复现 | `Mimosa.ps1 scan build/g01-probe --deep --json` + sealed scan | `scan`：4 symbols/3 edges（含 Caller→Callee.value）；sealed `pathAnalysis=0` | 2026-11-13 |
| G0-2 接收器 | `Accept-G02Evidence.ps1`（非管理员报告） | `G02_REJECTED`：skipped=2；接收器按预期拒绝 | 2026-11-13 |
| MSI 环境预检 | `Test-RcMsiEnvironment.ps1` | `MSI_ENV_NOT_READY`：非管理员 + 真实账本存在 | 2026-11-13 |
| G0-1 工具尝试 | `Mimosa.ps1 semgrep install --accept-license` + `security-scan run --deep` | Semgrep installed/healthy；入口 shim 因命令注入风险已回退，`semgrepAvailable=false`；扫描仍 partial/inconclusive、callEdges=0、2 medium advisory | 2026-11-13 |
| G0-1 链路定位（8 文件） | `scan build/g01-flow --deep --json` + `security-scan run` | deep：21 symbols/20 edges（含跨文件边）；sealed：`pathAnalysis=not_applicable`、0/0/0、0 findings；`project_model`/`business_logic_evidence`=not_applicable | 2026-11-13 |
| G0-1 链路定位（9 文件含 sink） | `Repro-G01-JavaFlow.ps1` | deep：21 symbols/23 edges；sealed：0 findings/0 path；`G01_PIPELINE_REPRODUCED`，exit 0 | 2026-11-13 |
| G0-1 IR enforce 对照 | `scan --stdin java --ir-mode enforce --fail-on high --chains build/g01-flow` | sink 2 high（exit 2）；PreparedStatement/白名单/常量 SQL/仅拼接/仅入口均 0 | 2026-11-13 |
| G0-1 Semgrep core 复跑 | 设置 `MIMOSA_SEMGREP_CORE_PATH` 后 `scan --deep` | 输出与默认逐字节相同（SHA-256 `121183ac…`）；Java IR 仍 partial | 2026-11-13 |
| G0-2 接收器硬化 | `Accept-G02Evidence.ps1` 非管理员真实报告 + 标注合成形状 | 非管理员 `G02_REJECTED`（skipped=2、无特权标记、无 2/0/0/0）；合成形状 `G02_PASS`（仅逻辑自测，非真实证据）；G0-2 仍 NOT_VERIFIED | 2026-11-13 |
| GATE-15/16 安全验收重构 | `tools/security/Test-SecurityAcceptance.ps1` | `SECURITY_ACCEPTANCE_VERIFIED`：semgrep 3/0；gate controls；依赖 32/30 未知；OSV 28 unique/0 known/0 unknown；现代 22/0；正式 119/0；真实 hook 哈希不变 | 2026-11-13 |
| GATE-15 OSV 控件 | `node tools/security/Test-OsvDependencyCheck.mjs` | `OSV_DEPENDENCY_CONTROLS_VERIFIED`：found/no-known/unavailable 三态 | 2026-11-13 |
| GATE-17 Hook 临时验证 | `node tools/security/Test-BillingSecurityHookReplacement.mjs` | `HOOK_REPLACEMENT_CONTROLS_VERIFIED`：安装/正常/注入/弱加密/符号链接/工具缺失/不完整输出/Hook 损坏拒绝；备份恢复；全新 checkout 中文空格 | 2026-11-13 |
| GATE-17 Hook 正式安装 | `Install-BillingSecurityHook.ps1 -Apply` + 真实 `git commit` | 新 `3d0098ac...`；旧 `373de4fe...` 双备份；首次提交 `7070d16` 输出 `BSG_OK staged=1 java=0`；安装后失败关闭复核通过 | 2026-11-13 |
| GATE-17 Hook 类路径升级 | `Prepare-SecurityGate.ps1` + 重装 Hook + `git commit b99da8b` | 当前 `3d0098ac...`；`BSG_OK staged=9 java=2 sqlSinks=0`；升级后临时/真实失败关闭复核通过 | 2026-11-13 |
| R12-07m 期初受权写入 | `mvn -B test -Dtest=TradeOpeningBalanceServiceTest` | 5/0/0/0；期初库存成本池/往来/资金/防重复/失败回滚/期初后采购销售收款项核销 | 2026-11-14 |
| 正式全量回归（期初写入后） | `mvn -o -B test` | 1302 / 0 fail / 0 error / 21 skip / BUILD SUCCESS | 2026-11-14 |
| **G0-2 管理员 PASS** | `Invoke-G02SymlinkTests.ps1 -Run` + `Accept-G02Evidence.ps1 -RunLog ... -MavenLog ...` | XML `tests=2 skipped=0 failures=0 errors=0`；两方法名齐全；`elevated=True`、`mavenExit=0`、Maven `BUILD SUCCESS`；输出 `G02_PASS` | 2026-11-13 |
| R12-03c 政策隔离实现 | `mvn -o -B -f p5-modern/pom.xml -pl billing-integration -am test -Dtest=ApprovedFinancePolicyTest` | 25/0/0/0；D-08/09/10/11 正负例与双口径预览/CSV | 2026-11-13 |
| R12-03c 现代回归 | `P5_PROTOTYPE_STAGE=true mvn -o -B -f p5-modern/pom.xml verify` | UI Kit 2 / 共享 11 / 集成 143 / 原型 48 = 204，0 fail / 0 error / 0 skip | 2026-11-13 |
| R12-03d D-11 业务服务 | `mvn ... -Dtest=ReceivableAgingServiceTest` | 3/0/0/0；端口注入/双口径/CSV/预览/错误路径 | 2026-11-13 |
| R12-07l 期初计划 | `mvn ... -Dtest=ApprovedFinancePolicyTest,OpeningBalancePlanTest` | 32/0/0/0；政策 25 + 期初 7 | 2026-11-13 |
| R12-07k 便携导出 | `Test-PortableExportSmoke.ps1`（portable acceptance 内） | `EXPORT_OK rows=144 bytes=13750 bom=true header=true`；exit 0 | 2026-11-13 |
| R12-07k 中文/空格路径 | `Test-PortableUnicodePath.ps1` | `PORTABLE_UNICODE_PATH_VERIFIED`；seed 145、check 0、GUI 家庭成员登录；程序目录无 DB | 2026-11-13 |
| G0-1 Git 门禁 ENOBUFS | `mimosa scan . --deep --no-deps --json`（默认与 10k 边上限） | 默认输出 362,973,435 bytes（callGraph 228,924,639、100,000 边、truncated）；10k 边 35,583,650 bytes 但仍 partial；`scanner_enobufs` 为结构性 | 2026-11-13 |
| GATE-13 隔离控制 | `Test-IsolatedEngineeringControls.ps1` | `ISOLATED_ENGINEERING_CONTROLS_VERIFIED`：IR enforce sink 2 high/安全 0；现代 22/0/0/0；正式 42/0/0/0；G0-2 24/2 skip；真实账本元数据不变 | 2026-11-13 |
| R12-07k 便携替换/配置恢复 | `Test-RcPortableAcceptance.ps1`（扩展） | `PORTABLE_DEPLOYMENT_VERIFIED`：A2 替换 GUI/check/backup 145；导出 144 行/BOM；ZIP SHA/字节/版本与包内 jar/指南匹配；损坏实时库 exit 2 文件保留、恢复 145；坏 data.dir exit 5 无回退；恢复 145 | 2026-11-13 |
| V3 skip 清零 | `BILLING_P4_R2_GUI_DIR=… mvn -o -Dtest=TradeGuiE2ETest test`（全 20 测试） | 20 / 0 fail / 0 err / **1 skip**（native picker 需另一环境变量）→ 补跑 `BILLING_P5_NATIVE_EXPORT_DIR=… #nativeInventorySaveThroughWindowsPicker` → 1 / 0 / 0 | 2026-11-15 |
| V3 skip 台账结论 | — | 正式 22 skip = 20 GUI 环境变量门控（本全部在当前 HEAD 真实窗口执行通过）+ 2 符号链接（G0-2 管理员已 PASS，evidence/gate0/）；无未验证残留 | 2026-11-15 |
| V3.3 门禁扩容 | `node tools/security/Test-BillingSecurityGate.mjs` | BSG_CONTROLS_VERIFIED；15/15（7 新非 Java 用例：ps1 IEX/Encoded、fxml script、xp_cmdshell、凭据字面量 拒绝 + 安全 ps1/fxml/占位符 接受） | 2026-11-15 |
| V3.3 CVE 首跑 | `java`… `CveGovernanceScan.ps1`（联网） | SCAN_COMPLETED_NO_KNOWN_VULNERABILITIES；27 包行/25 查询/0 known/0 unknown；Skip 分支=SCAN_SKIPPED_NO_CVE_VERDICT | 2026-11-15 |
| V3.3 账本封印 | `node tools/security/Seal-EvidenceLedger.mjs --selftest` + `--verify` | 自测 4 场景 PASS；证据树 540→543 项，`EVIDENCE_LEDGER_VERIFIED entries=1083 head=5a5d8287…` | 2026-11-15 |
| V3.3 多用户干跑 | `Test-WindowsMultiUserIsolation.ps1 -Phase Seed`（沙箱 LOCALAPPDATA） | seed.result=PASS（statsExit=0、宽 ACL 条目=0、db sha 记录）；实机双用户 EXECUTION_BLOCKED | 2026-11-15 |
| V3.3 回归豁免说明 | 应用源码零变更（diff=0），按指令不重复昂贵全量回归；门禁控制套件终验通过 | 沿用 cfd8ed8 全量基线 1328/0/0/23 + 150/0/0 | 2026-11-15 |

| V3.4.1 G0V2-14 双层覆盖 | `node tools/security/Test-G0V2-14Taint.mjs` | PASS：40 sink / 21 拦 / 19 放；全库 main 423 文件/714 sink/1 pending；test 202/197/0；Semgrep 625 文件 1 advisory | 2026-11-15 |
| V3.4.1 门禁控制组 | `node tools/security/Test-BillingSecurityGate.mjs` | BSG_CONTROLS_VERIFIED 22/22（新增 R7 例外哈希/待批/stale、Semgrep 不可例外、同线互证、wrapper 拒绝） | 2026-11-15 |
| V3.4.1 许可证审计 | `node tools/security/LicenseAudit.mjs --write-notices ...` | 32/32 依赖许可解析 OK、0 禁止项；ZIP app/lib 32/32；runtime（Oracle）/assets REVIEW；notices 128KB | 2026-11-15 |
| V3.4.1 CVE 例外门禁 | `node Test-CveExceptionGate.mjs` + wrapper clean/vuln/approved | 10/10 控制；clean=0、vuln=2、approved=0；真实复扫 25 包 0 known | 2026-11-15 |
| V3.4.1 历史 finding 回归 | `TxnRepositoryTest` / `ConsistencyFuzzTest` | 29/0/0/0（含注入载荷回归）；2/0/0/0；Mimosa ledger 3 open 保留（validate 拒绝升级） | 2026-11-15 |
| V3.4.1 业务定向 | 7 个 trade 套件 + p5-modern 全模块 | 24/0/0/0；p5 151/0/0/0（D5 25 数据集 7/7） | 2026-11-15 |
| V3.4.1 候选重建 | `Build-RcPortable.ps1` ×2 + `Test-RcPortableAcceptance.ps1` | 187 项含 THIRD_PARTY_NOTICES；sha `93f6d784…` 两次一致；PORTABLE_DEPLOYMENT_VERIFIED | 2026-11-15 |
| V3.4.1 证据封印 | `Seal-EvidenceLedger.mjs --append/--verify` | 追加 629 文件；1712 项 verify PASS（终封 head 见矩阵/复活指南） | 2026-11-15 |

| V4.0 CVE 计划触发 | Task Scheduler 一次性验证触发器 + 周任务恢复 | 2026-11-16 19:49:16 真实触发 result=0；25/25 0 known；修复电池拒绝 0x800710E0 并启用 StartWhenAvailable；周任务下次 2026-11-23 09:00 | 2026-11-16 |

| V4 报表正确性 | `ReportWorkspaceTest,ReportWorkspaceScaleTest` | 11 + 18 / 0 fail / 0 error；0–1200 行边界、分组、导出、权限 | 2026-11-16 |
| V4 全 p5（含 25 集） | `mvn -o -f p5-modern/pom.xml test` | integration 170 + formal-isolated 12 + inventory 20 + ui-kit 2 = **204 / 0 / 0 / 0** | 2026-11-16 |
| V4 数据集 GUI | `DatasetBrowserStageTest` + `UnifiedIsolatedStageTest` | 真实 Stage 逐集 25；商贸 FXML+财务分析+25 集；正式写入→刷新 | 2026-11-16 |
| V4 Temurin 候选 | `Fetch-Temurin21.ps1` + `Build-RcCandidate/RcPortable` | Temurin 21.0.13+9 SHA-256 校验；ZIP 201 项 `699ff510…` 两次一致 | 2026-11-16 |
| V4 双部署验收 | `Test-RcPortableAcceptance.ps1` | `PORTABLE_DEPLOYMENT_VERIFIED`；真实账本元数据未变 | 2026-11-16 |
| V4 CVE 计划触发 | Task Scheduler 一次性验证触发器 | 2026-11-16 19:49:16 result=0；25/25 0 known；周任务 11-23 | 2026-11-16 |

| V4 跨 app-image 可重现修复 | `Build-RcPortable.ps1` 统一 stage 时间戳 + 三次构建 | ZIP `21386f6b…` 三次一致（含重新 jpackage）；终止哈希漂移 | 2026-11-16 |

| V4 证据终封 | `Seal-EvidenceLedger.mjs --append/--verify` | 2416 项，head `ff55fcb4…`，verify PASS | 2026-11-16 |

| V4.1 统一视图 | `UnifiedIsolatedStageTest`（FormalWorkspaceView） | 3 Tab 正式 FXML + 25 数据集；正式下单→刷新 1/0/0 | 2026-11-16 |
| V4.5 逐集验收 | 适配器 14 项（含 25 集导出/筛选/206 行/参数） | 14 / 0 / 0 / 0；修复 inventory-ledger/funds-flows 搜索缺口 | 2026-11-16 |
| V4.2–4.4 服务层 | 8 类正式业务测试 | 57 / 0 / 0 / 0（订单 11、业务流 10、库存 33、资金核销 6、凭证 7） | 2026-11-16 |

| V4.1–V4.5 证据终封 | `Seal-EvidenceLedger.mjs --append/--verify` | 3136 项，head `ea2b09df…`，verify PASS | 2026-11-16 |
| V4.6 排序 | `ReportMultiSortTest`（billing-integration） | 15 / 0 / 0 / 0；多级/方向/空值/稳定/分页/拒绝/迁移/联动/权限 | 2026-11-17 |
| V4.6 数据集 | `FormalIsolatedDatasetQualityTest`（billing-formal-isolated） | 7 / 0 / 0 / 0；六空集升级 + 1005 行 21 页 + 导出值级 | 2026-11-17 |
| V4.6 GUI | `ShowcaseStageTest`（真实 Stage） | 6 / 0 / 0 / 0；多字段排序配置/保存/恢复/撤权；截图 evidence/v46/ | 2026-11-17 |
| V4.6 全 reactor | `P5_PROTOTYPE_STAGE=true mvn -o -B -f p5-modern/pom.xml verify` | UI 2 + 共享 11 + 集成 186 + formal-isolated 23 + 原型 48 = 270 / 0 / 0 / 0 BUILD SUCCESS | 2026-11-17 |
| V4.6 证据封印 | `Seal-EvidenceLedger.mjs --append/--verify` | 3860 项，head `e4921a12…`，verify PASS | 2026-11-17 |
| V4.7 引擎 | `DecisionEnginesTest` + 既有（billing-inventory-intelligence） | 48 / 0 / 0 / 0（新增 37） | 2026-11-17 |
| V4.7 场景 | `FormalDecisionCenterTest`（billing-formal-isolated） | 10 / 0 / 0 / 0（A–H + 采纳 + 性能守卫） | 2026-11-17 |
| V4.7 GUI | `DecisionCenterStageTest`（真实 Stage） | 2 / 0 / 0 / 0 | 2026-11-17 |
| V4.8 壳 | `UnifiedProductShellStageTest`（真实 Stage） | 3 / 0 / 0 / 0（导航/跨模块+重启/撤权） | 2026-11-17 |
| V4.8 全 reactor | `P5_PROTOTYPE_STAGE=true mvn -o -B -f p5-modern/pom.xml verify` | UI 2 + 引擎 48 + 集成 186 + formal-isolated 38 + 原型 48 = **322 / 0 / 0 / 0** BUILD SUCCESS | 2026-11-17 |
| V4.9 全业务链/金向量 | `FormalFullChainAcceptanceTest` | 3 / 0 / 0 / 0；期初→采购→应付→付款→核销→凭证→报表；销售→应收→成本/毛利；退货/冲销/重启；期初冲销重建 | 2026-11-17 |
| V4.9 并发 | `ConcurrencySafetyAcceptanceTest` | 3 / 0 / 0 / 0；10 并发销售恰好 5 成功；同键 8 线程 1 单；并发核销 1 成功；无重复凭证 | 2026-11-17 |
| V4.9 权限 | `PermissionMatrixAcceptanceTest` | 3 / 0 / 0 / 0；无会话/模块/COST/EXPORT/仓库/聚合前过滤；修复 D49-01 | 2026-11-17 |
| V4.9 报表边界 | `ReportBoundaryAcceptanceTest` | 1 / 0 / 0 / 0；200/201/500/1005 行、6 页边界、301/1006 行导出、多字段排序逐行一致 | 2026-11-17 |
| V4.9 故障注入 | `FaultInjectionRecoveryTest` | 4 / 0 / 0 / 0；损坏库不覆盖、无效根、busy/locked、损坏备份/错误确认/有效恢复+重启 | 2026-11-17 |
| V4.9 性能 | `PerformanceStabilityAcceptanceTest` | 1 / 0 / 0 / 0；查询 18ms、导出 8ms、决策 62ms、备份 59ms、100 轮 0MB、线程 5→5 | 2026-11-17 |
| V4.9 决策安全 | `FormalDecisionCenterTest`（新增 1） | 11 / 0 / 0 / 0；计算不自动下单；采纳仅草稿 | 2026-11-17 |
| V4.9 GUI 全流程 | `UnifiedProductShellStageTest`（新增 1） | 4 / 0 / 0 / 0；首页→数据集导出→报表→决策重算→安全页→重启；修复 D49-02 | 2026-11-17 |
| V4.9 formal-isolated 全模块 | `mvn -o -B -f p5-modern/pom.xml -pl billing-formal-isolated test` | **55 / 0 / 0 / 0** BUILD SUCCESS | 2026-11-17 |
| V4.9 全 reactor | `P5_PROTOTYPE_STAGE=true mvn -o -B -f p5-modern/pom.xml verify` | UI 2 + 引擎 48 + 集成 186 + formal-isolated 55 + 原型 48 = **339 / 0 / 0 / 0** BUILD SUCCESS | 2026-11-17 |
| V5.0 候选构建 | `Build-RcCandidate.ps1 -SkipTests` + `Build-RcPortable.ps1` ×2 | ZIP `21386f6b…`、JAR `92e3a831…`，两次逐字节一致；201 项 | 2026-11-17 |
| V5.0 来源核对 | `Verify-RcProvenance.ps1` | `RC_PROVENANCE_VERIFIED`；233 哈希 0 失败；formalSourceDiff=UNCHANGED | 2026-11-17 |
| V5.0 便携验收 | `Test-RcPortableAcceptance.ps1` | `PORTABLE_DEPLOYMENT_VERIFIED`；A/B 隔离、备份/恢复 145、损坏库 exit 2、坏配置 exit 5、导出 144 行 | 2026-11-17 |
| V5.0 中文路径 | `Test-PortableUnicodePath.ps1` | `PORTABLE_UNICODE_PATH_VERIFIED`；真实 GUI 窗口 PASS；程序目录无 DB | 2026-11-17 |
| V5.0 许可证 | `LicenseAudit.mjs`（候选运行时） | 依赖 32/32 OK；Temurin 21.0.13 OK；素材 13 PNG REVIEW_REQUIRED；整体 REVIEW_REQUIRED | 2026-11-17 |
| V5.0 安全控制 | `Test-BillingSecurityGate.mjs` / `Test-G0V2-14Taint.mjs` / `Test-CveExceptionGate.mjs` / `OsvDependencyCheck.mjs` | BSG_CONTROLS_VERIFIED；G0V2-14_TAINT=PASS；CVE 例外门禁 PASS；OSV 0 漏洞 | 2026-11-17 |
| V5.0 正式模块全量 | `mvn -o -B test`（根模块） | **1329 / 0 fail / 0 error / 23 skip**；skip = 2 符号链接（需管理员，G0-2 已单独 PASS）+ 21 真实窗口用例（环境变量门控，历史已单独执行）；`build/v50-formal-full.log` | 2026-11-17 |
| V5.0 候选最终来源核对 | `Verify-RcProvenance.ps1`（repoHead `4ada7d4`） | sourceCommit=`1f3ffa8…`；formalSourceDiff=UNCHANGED；`RC_PROVENANCE_VERIFIED` | 2026-11-17 |
| V5.0 正式 GUI 全套 | `BILLING_P4_R2_GUI_DIR=build/gui-e2e-v50 BILLING_P5_NATIVE_EXPORT_DIR=... mvn -Dtest=TradeGuiE2ETest test` | **21 / 0 / 0 / 0**（574.4s；真实窗口；受保护文件未修改） | 2026-11-17 |
| V5.1 恢复中断审计 | `FaultInjectionRecoveryTest`（新增 1 用例） | **5 / 0 / 0 / 0**；改名→复制窗口复现；`.replaced_` 保留；人工改回原数据完整 | 2026-11-17 |
| V5.1 财务/恢复抽查 | `FormalFullChainAcceptanceTest,FaultInjectionRecoveryTest` | **7 / 0 / 0 / 0** | 2026-11-17 |
| V5.1 现代 reactor | `P5_PROTOTYPE_STAGE=true mvn -o -B -f p5-modern/pom.xml verify` | UI 2 + 引擎 48 + 集成 186 + formal-isolated **56** + 原型 48 = **340 / 0 / 0 / 0** | 2026-11-17 |
| V5.1 候选重建 | 修正包内指南后 `Build-RcCandidate` + `Build-RcPortable` ×2 | ZIP `e32d7e87…` 两次逐字节一致；JAR `92e3a831…`；201 项 | 2026-11-17 |
| V5.1 来源/部署 | `Verify-RcProvenance` + `Test-RcPortableAcceptance` + `Test-PortableUnicodePath` | `RC_PROVENANCE_VERIFIED`；`PORTABLE_DEPLOYMENT_VERIFIED`；`PORTABLE_UNICODE_PATH_VERIFIED` | 2026-11-17 |
| V5.1 ZIP 载荷冒烟 | 解压 ZIP + Temurin 运行 `com.billing.Launcher`（smoke 6s，隔离沙箱） | **exit 0**；Schema v17；主窗口显示；首页加载；自动备份；干净关闭 | 2026-11-17 |
| V5.1 许可证 | `LicenseAudit.mjs`（新 ZIP） | 依赖 32/32；Temurin OK；13 PNG REVIEW_REQUIRED | 2026-11-17 |
| V6.0 恢复守卫 | `RestoreRecoveryGuardTest`（根模块） | **8 / 0 / 0 / 0**；缺失主库不建空账本；staging 转正/旧库回退/提交清理 | 2026-11-17 |
| V6.0 现代集成 | `ModernWorkspaceIntegrationTest`（根模块） | **4 / 0 / 0 / 0**；FXML 数据集/决策页、25 集 run/export、CSV 写盘、PageLoader 导航 | 2026-11-17 |
| V6.0 真实打印 | `PrintToPdfAcceptanceTest` | **1 / 0 / 0 / 0**；A4 多页报表 → Microsoft Print to PDF（5 页 PDF） | 2026-11-17 |
| V6.0 正式全量 | `mvn -o -B test` | **1342 / 0 fail / 0 error / 23 skip**（skip 分类同 V5.0） | 2026-11-17 |
| V6.0 现代 reactor | `P5_PROTOTYPE_STAGE=true mvn -o -B -f p5-modern/pom.xml verify` | UI 2 + 引擎 48 + 集成 186 + formal-isolated 56 + 原型 48 = **340 / 0 / 0 / 0** | 2026-11-17 |
| V6.0 扩展压测 | `PerformanceStabilityAcceptanceTest -Dbilling.perf.loop=5000` | **1 / 0 / 0 / 0**；5000 轮查询+导出，堆增长 0MB、线程 5→5（13.6s）；1h/3h 未执行 | 2026-11-17 |
| V6.0 最终候选 | `Build-RcCandidate` + `Build-RcPortable` ×2（2.1.0 现代依赖） | ZIP `468add90…` 两次逐字节一致；JAR `d247724e…`；206 项 | 2026-11-17 |
| V6.0 来源/部署 | `Verify-RcProvenance` + `Test-RcPortableAcceptance` + `Test-PortableUnicodePath` | 243 哈希 0 失败；双部署/中文空格 PASS | 2026-11-17 |
| V6.0 ZIP 页面冒烟 | 解压 ZIP，`billing.smoke.nav=DATASETS/INVENTORY_AI` | 两页 FXML 均加载，exit 0 | 2026-11-17 |
| V6.0 许可证 | `LicenseAudit.mjs`（37 运行时依赖 + 候选运行时） | 37/37 OK；Temurin OK；13 素材 OK；0 禁止项 | 2026-11-17 |
| V6.0 依赖安全 | `DependencyInventory` + `OsvDependencyCheck` | 策略 PASS；37 包 0 已知漏洞 | 2026-11-17 |
| V6.0 安全控制 | BSG controls / G0V2-14 / CVE exception gate | 全 PASS；G0-1/R7 保持阻断/待审 | 2026-11-17 |
| V6.1 恢复矩阵 | `RestoreRecoveryGuardTest`（扩至 12） | **12 / 0 / 0 / 0**；多 `.replaced_`/SWITCHED/损坏主库/ROLLED_BACK | 2026-11-17 |
| V6.1 25 集全管线 | `FormalIsolatedDatasetQualityTest`（新增 all25） | **8 / 0 / 0 / 0**；25/25 读取/搜索/条件/排序/分页/汇总/导出 | 2026-11-17 |
| V6.1 家庭财务 | 10 个服务/授权套件 | **101 / 0 / 0 / 0** | 2026-11-17 |
| V6.1 商贸 | 9 个贸易套件 + 隔离全链/并发 | **46 + 6 / 0 / 0 / 0** | 2026-11-17 |
| V6.1 安全 | 路径/注入/隔离/权限 | **106 + 3 / 0 / 0 / 0**；撤权修复 5/0 | 2026-11-17 |
| V6.1 1h 稳定性 | `PerformanceStabilityAcceptanceTest -Dbilling.perf.minutes=60` | **1 / 0 / 0 / 0**；57 844 轮、31MB、线程 5、quick_check PASS（3602s） | 2026-11-17 |
| V6.1 3h 稳定性 | 同测试 `minutes=180` | **NOT_VERIFIED**（会话时间限制；脚本可复跑） | 2026-11-17 |
| V6.1 正式全量 | `mvn -o -B test` | **1347 / 0 / 0 / 23 skip** | 2026-11-17 |
| V6.1 现代 reactor | `P5_PROTOTYPE_STAGE=true mvn -o -B -f p5-modern/pom.xml verify` | **341 / 0 / 0 / 0**（formal-isolated 57） | 2026-11-17 |
| V6.1 最终候选 | `Build-RcCandidate` + `Build-RcPortable` ×2 | ZIP `b505f475…` 两次一致；JAR `1db8b956…`；206 项 | 2026-11-17 |
| V6.1 来源/部署 | provenance + portable acceptance + unicode | 243/0；双部署/中文空格 PASS | 2026-11-17 |
| V6.1 ZIP 页面 | smoke nav DATASETS/INVENTORY_AI | 两页 FXML 加载 exit 0 | 2026-11-17 |
| V6.1 许可证 | LicenseAudit（37 依赖/运行时/素材） | 37/37 OK；Temurin OK；13 素材 OK | 2026-11-17 |
| V6.1 依赖安全 | DependencyInventory + OSV | 策略 PASS；37 包 0 漏洞 | 2026-11-17 |
| V6.1 字号/弹窗补丁 | `mvn -o -B test`（含小屏登录适配） | **1350 / 0 / 0 / 23 skip**；`DialogSizingTest` 2/0、`SecuritySessionListenerTest` 1/0、`SettingsAndThemeTest` 6/0 | 2026-11-18 |
| V6.1 补丁候选 | `Build-RcCandidate`（Temurin 21.0.13）+ `Build-RcPortable` ×2 | ZIP `465a1d77…` 两次逐字节一致；JAR `b4d3a7a9…`；206 项；77 228 649 字节 | 2026-11-18 |
| V6.1 补丁来源/部署 | provenance + portable acceptance + unicode | `RC_PROVENANCE_VERIFIED` 243/0；`PORTABLE_DEPLOYMENT_VERIFIED`；`PORTABLE_UNICODE_PATH_VERIFIED` | 2026-11-18 |
| V6.1 补丁 ZIP 页面 | smoke nav DATASETS/INVENTORY_AI | 两页 FXML 加载 exit 0；字号设置 100% 读取正常 | 2026-11-18 |
| V6.1 补丁许可证 | LicenseAudit（候选运行时/37 依赖/素材） | 37/37 OK；Temurin 21.0.13 OK；13 素材 OK | 2026-11-18 |
| V6.1 补丁 OSV 控制 | `Test-OsvDependencyCheck.mjs` | `OSV_DEPENDENCY_CONTROLS_VERIFIED`；依赖闭包未变（V6.1 37 包 0 漏洞） | 2026-11-18 |
| V6.1 补丁 Mimosa | deep scan | **INCONCLUSIVE**：4 条既有 tools 静态 advisory；覆盖缺口；不宣称项目安全 | 2026-11-18 |
| V6.1 补丁证据 | `Seal-EvidenceLedger` append + verify | entries=11647；head=`33fd1b5a…`；`EVIDENCE_LEDGER_VERIFIED` | 2026-11-18 |
