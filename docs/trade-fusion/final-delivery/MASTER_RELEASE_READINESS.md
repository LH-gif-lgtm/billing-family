# 发布就绪

状态：**INCOMPLETE — 不可发行**。

已具备：正式商贸核心、1297 项回归、R11 UI Kit/契约/合成适配器、R10 决策原型。
已具备（2026-11-12）：25 数据集、单一库存算法、财务计算契约、凭证授权读、合成迁移引擎、隔离 app-image（BillingRC，176MB）+ 沙箱启动冒烟。
已具备（2026-11-13）：候选来源核对（`RC_PROVENANCE_VERIFIED`，219 项哈希 0 失败，sourceCommit `7ba77b8`）；只读 MDB SPI + 合成夹具 + Jackcess 真实 Jet 只读解码（生成样本）；app-image 安装/卸载/重装生命周期预演（145 账单保留）；候选级备份/损坏拒绝/恢复（145 账单不变）；per-machine MSI 已构建并通过载荷/GUI 校验（`INSTALLER_BUILT`，未签名）。
已定位（2026-11-13）：G0-1 封印扫描的 `pathAnalysis` 不消费 Java `callGraph.factsV1`；同一引擎的 IR enforce 能检测合成 sink（2 high，安全对照 0）。证据见 `G0-1_PIPELINE_LOSS_ANALYSIS.md`；G0-1 仍 BLOCKED，等供应商修复或补偿批准。
已具备（2026-11-13，隔离验证）：`ISOLATED_ENGINEERING_CONTROLS_VERIFIED`（IR enforce/参数绑定/敏感读/成本导出/仓库隔离/撤权/路径/备份/变更审查）；便携同版本替换与坏配置失败关闭/恢复通过（145 账单保留）。均非 G0_PASS/RELEASE_APPROVED。
已通过（2026-11-13）：**G0-2** 管理员真实执行 2 tests / 0 skipped / 0 failures / 0 errors；`Accept-G02Evidence.ps1` 复核原始 Surefire + 助手摘要 + Maven 日志 → `G02_PASS`。证据 `evidence/gate0/g02-pass-20261113-1907/`。**G0-2 PASS 不等于 Gate 0 PASS。**
已具备（2026-11-14，隔离）：**期初建账全链路**——期初建账→总账凭证（四类映射，平衡、可追溯、幂等不重复）→冲销（单据/凭证/库存成本/往来/资金全反向 + 下游保护）→重新建账→JavaFX 正式界面与真实窗口 GUI E2E；正式回归 1306/0/0/21 → 1309/0/0/22、GUI E2E 1/0/0（`OPENING_BALANCE_ACCEPTANCE_V1.md`，`evidence/v1-opening-gui/`）。
已具备（2026-11-14，隔离）：**D-11=B 双口径应收账龄正式侧落地**——正式服务（开票账龄 + 到期逾期、缺到期日单列不推断、VOID/零余额不参与）+ 会计页账龄卡 UI + 与已批政策实现共享金向量逐桶一致 + 字节可比 CSV 导出；双回归 正式 1309/0/0/22 + 集成 145/0/0。均非正式数据验收。
已具备（2026-11-14，隔离）：**V2.0 统一报表 + 最新 ZIP 候选**——统一报表审计（`UNIFIED_REPORT_AUDIT_V2.md` GAP-1..5 全闭环）；正式毛利服务 COST 门禁 fail-closed（与现代 hasCostPermission 语义对齐）；应付账龄正式服务+金向量；ReportGateway 两个数据集状态如实更新（POLICY_APPROVED_FORMAL_ADAPTER_REQUIRED）；报表中心新增商贸 4 Tab（总览/毛利周转/账龄/凭证，复用期间导航+CSV+打印，撤权即清空重载）；**ZIP 候选从最新 HEAD 重建**：`PORTABLE_ARCHIVE_BUILT` + `RC_PROVENANCE_VERIFIED`（219 哈希 0 失败，sourceCommit=1b11876…）+ 打包 jar 功能探针 10/10（期初/账龄/毛利 COST/冲销/重建）+ `PORTABLE_DEPLOYMENT_VERIFIED`（A/B 双部署隔离/备份恢复/损坏拒绝/坏配置拒绝/中文空格路径）。正式全量 1316/0/0/22 + 集成 150/0/0。
已具备（2026-11-17，隔离）：**V4.7 智能库存完整化 + V4.8 统一产品壳**——九引擎件套/正式事实/决策中心（A–H+追溯+采纳草稿）/统一壳导航（正式页面+25 数据集+决策中心+数据安全）/跨模块一致性/重启持久化/撤权即时生效；全 reactor 322/0/0/0；隔离候选可启动。正式载荷零改动，非发行包。
已具备（2026-11-17，隔离）：**V4.6 报表与数据集质量收口**——多字段排序（含旧方案迁移与拒绝非法/重复字段，不下推 SQL）；六空数据集经真实业务夹具升级 VERIFIED 并逐集完整管线；1005 行大数据与导出值级/隐藏列验证；真实 Stage GUI E2E；全 reactor 270/0/0/0；证据封印 3860 项。均非正式数据验收，实机打印仍 NOT_VERIFIED。
已具备（2026-11-13，隔离）：独立于 Mimosa 的安全验收方案 `SECURITY_ACCEPTANCE_VERIFIED`（本地 Semgrep 3/0、gate controls、依赖清单 32/30 未知 + OSV 28/0 known/0 unknown、现代 22、正式 119）；Hook 已按 V7.2 正式替换：新 `3d0098ac...`，旧 Mimosa `373de4fe...` 双备份；首次提交 BSG_OK；`HOOK_REPLACEMENT_CONTROLS_VERIFIED`。OSV 28/0/0。依赖 CVE CI 与 MDB 范围待批。G0-1 仍 BLOCKED。
未具备：正式授权 UI、真实小管家 MDB 迁移 `OUT_OF_CURRENT_RELEASE_SCOPE / USER_APPROVED`（代码/测试/证据保留）、MSI/EXE 安装与升级验收、备份恢复演练、真实性能/安全验收、Gate 0（仍受 G0-1 阻断）、正式会计适用性（D-08～D-11 已选并隔离实现，APPROVED_ISOLATED）、发行批准。

最小人工动作：
1. 批准 V2 正式准入细则与依赖 CVE CI；Hook 替换已完成。
2. 审批新安全验收方案/是否并行/是否替换 hook（D-12）；批准联网依赖 CVE 工具。
3. 确认旧 MDB 范围变更（取消真实迁移、保留代码）。
4. 确认 D-01～D-04（如仍适用）；D-08～D-11 已选并隔离实现。
5. 批准试点与最终发行。

V3.4.1 更新（2026-11-15，HEAD `af6d3cd`）：
- 便携候选已按新打包规则重建（187 项，含 `THIRD_PARTY_NOTICES.md`），
  `sha256=93f6d784…`，连续两次构建一致；`PORTABLE_DEPLOYMENT_VERIFIED`；
- 依赖许可证 32/32 可解析、0 禁止项；`LicenseAudit.mjs` 可离线复跑；
- 仍不可发行：Gate 0 未批准；G0V2-15 实机多用户/DPI 未验；
  内嵌 Oracle JDK 运行时再分发条款待 Q6；素材来源待 Q7；B1 待用户决定。

V4.0 更新（2026-11-16，HEAD `f40f8c6`）：
- 报表正确性修复；25 数据集隔离适配（dev-only）；现代 dev 浏览器/统一入口；
- 运行时切换 Temurin 21.0.13+9（GPLv2+CE），ZIP `699ff510…`（201 项）两次构建一致；
- `PORTABLE_DEPLOYMENT_VERIFIED`；许可证仅素材来源待确认；
- 仍不可发行：Gate 0 未批准、多用户/DPI 未验、6 决策集参数待政策、现代 UI 未入正式载荷。

V4.9 + V5.0 更新（2026-11-17，基线 HEAD `1f3ffa8`）：
- V4.9 综合验收：全业务链金向量 3、并发 3、权限 3、报表边界 1、故障注入 4、性能 1、决策安全 11、真实 Stage 4，全部 PASS；
  修复 D49-01（适配器无会话读取）与 D49-02（退出竞态）；formal-isolated 55/0/0/0；全 reactor **339/0/0/0**；
- V5.0 候选：从当前 HEAD 重建 `BillingRC-2.1.0-portable.zip`（201 项，75 607 065 字节），
  ZIP `21386f6b…` 两次独立构建逐字节一致，JAR `92e3a831…`；`RC_PROVENANCE_VERIFIED`（233/0）；
- 双部署/备份恢复/损坏拒绝/坏配置/中文空格路径全部 PASS；许可证 32/32 + Temurin OK；
- 状态：`ENGINEERING_COMPLETE`（当前范围）/ `RELEASE_CANDIDATE_PARTIAL`；
- 仍不可发行：C（正式载荷接线）、D（真实账本）、E（最终发行）未批；Q7 素材、Q9 参数未决；
  G0-1 历史 BLOCKED 保持；真实双用户/多 DPI/实机打印/长时运行 NOT_VERIFIED。

V5.1 独立审计更新（2026-11-17，HEAD `51af658`）：
- 最终 ZIP JAR 实测 **0 个**现代工作台/25 数据集/决策中心类；正式导航无这些入口；
- 修正包内过时用户指南并重建：ZIP `e32d7e87…`（201 项，75 607 560 字节），两次构建逐字节一致；
- `RC_PROVENANCE_VERIFIED`（233/0）、`PORTABLE_DEPLOYMENT_VERIFIED`、`PORTABLE_UNICODE_PATH_VERIFIED`；
- ZIP 载荷冒烟 exit 0（Schema v17、主窗口、首页、自动备份、干净关闭）；
- formal-isolated **56/0/0/0**；现代 reactor **340/0/0/0**；
- 新发现 F-V51-01：恢复“改名→复制”窗口强杀后下次启动会建空账本；`.replaced_` 保留、人工改回可恢复；
  已写入包内手册，启动守卫修复需 C 审批；
- 结论：`RELEASE_CANDIDATE_PARTIAL`；经典产品可用（候选级），现代产品未入载荷，真实账本仍 DISABLED。

V6.0 更新（2026-11-17，候选 sourceCommit `0eec14b`）：
- **现代工作台已进入正式载荷**：正式 JAR 17 个现代类 + 2 个 FXML；导航含数据集（25）/智能库存；
  ZIP 载荷冒烟实际打开两页；25 集正式上下文 run/export；数据集 CSV 写导出目录；
- **恢复安全修复**：持久化状态机 + staging 先校验后切换 + 启动守卫（主库缺失且有 `.replaced_` 时失败关闭）；
  守卫测试 8/0；
- 最终候选 ZIP `468add90…`（206 项），JAR `d247724e…`，两次构建一致；243/0 provenance（243 哈希）；
- 正式全量 **1342/0/0/23**；现代 reactor **340/0/0/0**；真实窗口 GUI 21/0；真实 A4 打印到 PDF 5 页；
- LicenseAudit **37/37 OK + 素材 OK + Temurin OK**；OSV 37 包 0 漏洞；BSG/taint/CVE 门禁 PASS；
- 状态：`ENGINEERING_COMPLETE`（当前范围）/`RELEASE_CANDIDATE_PARTIAL`；
- 仍不可发行：D/E 未批、B 未批；真实第二用户/G0-1 BLOCKED；R7 待审；混合 DPI/长时/磁盘满 NOT_VERIFIED。

V6.1 更新（2026-11-17，候选 sourceCommit `57da5be`）：
- 十项独立审计完成；修复 F-V61-01（撤权旧成本残留）、F-V61-05（迟到计算结果）、
  数据集分组初始化、手册导航组名；
- 25 集全管线 25/25；恢复矩阵 12；正式 **1347/0/0/23**；现代 reactor **341/0/0/0**；
- 1h 稳定性 PASS（57 844 轮/31MB/线程 5）；真实打印 5 页 PDF；OSV 0；许可 37/37；
- 最终候选 ZIP `b505f475…`（206 项）、JAR `1db8b956…`；两次一致；243/0 provenance；
- 双部署/Unicode/损坏拒绝/页面冒烟 PASS；
- 状态：**ENGINEERING_COMPLETE + FINAL_AUDIT_COMPLETE + RELEASE_CANDIDATE_VERIFIED +
  READY_FOR_MANUAL_ACCEPTANCE + FINAL_RELEASE_PENDING_USER_APPROVAL**；
- 3h/混合 DPI/磁盘满 NOT_VERIFIED；D/B/E/R7/G0-1 待用户/外部。

V6.1 可用性补丁（2026-11-18，候选 sourceCommit `5e9ce93`）：
- 字号新增 150%/175%/200%；登录/PIN/错误/确认/编辑/商贸弹窗随字号放大；
- 登录窗口按桌面可用区域自适应，避免小屏高 DPI 超出屏幕；
- 库存权限保存前自动 PIN 二次验证，监听器异常不再反向误报保存失败；
- 正式全量 **1350/0/0/23**（新增字号/弹窗/监听器 3 项）；
- 新候选 ZIP `465a1d77…`（206 项，77 228 649 字节）、JAR `b4d3a7a9…`；两次构建一致；
- 243/0 provenance；双部署/Unicode/页面冒烟/许可 37/37 OK；OSV 依赖闭包未变；
- 状态不变：`RELEASE_CANDIDATE_VERIFIED + READY_FOR_MANUAL_ACCEPTANCE +
  FINAL_RELEASE_PENDING_USER_APPROVAL`；Mimosa 仍 INCONCLUSIVE，不宣称项目安全。
