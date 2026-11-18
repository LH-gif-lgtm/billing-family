# V6.1 最终交付报告

- 日期：2026-11-18（V6.1 字号/弹窗/权限验证补丁）
- 分支：`feature/trade-fusion-p4-r1-closure`
- 候选 sourceCommit：`5e9ce93f30903f236941339234ad448c509a059b`
- ZIP：`build/r12-portable/BillingRC-2.1.0-portable.zip`
- ZIP SHA-256：`465a1d777d51a9a45bb22f2f4f907d142bd219b96997f6817e37f44f1dae9954`（206 项，77 228 649 字节）
- 应用 JAR：`b4d3a7a9b11bffe1e6014b96ff1d81a708cd26bdf65eeeab54d3c9a929af19ef`
- Temurin 21.0.13+9 / Schema v17 / 37 运行时依赖
- 证据链：`EVIDENCE_LEDGER_VERIFIED entries=11647 head=33fd1b5a55a60b1ace19111b7ff2588f1d3f33d2615e3e6008af573f340a655d`
- 状态：
  - `ENGINEERING_COMPLETE`
  - `FINAL_AUDIT_COMPLETE`
  - `RELEASE_CANDIDATE_VERIFIED`
  - `READY_FOR_MANUAL_ACCEPTANCE`
  - `FINAL_RELEASE_PENDING_USER_APPROVAL`

## 1. V6.1 发现并修复的真实缺陷

| 编号 | 级别 | 问题 | 修复 | 验证 |
|---|---|---|---|---|
| F-V61-01 | P1（成本残留） | 智能库存打开后撤 COST，旧成本/建议仍显示 | onShow 重校验会话/BROWSE/COST/EXPORT，清空快照/页签 | `revokingCostClearsOpenDecisionCenterSnapshot` 5/0 |
| F-V61-05 | P1（迟到结果） | 撤权时后台计算完成回调回填旧快照；权限类失败保留旧成本 | `accessValid` 代际丢弃迟到结果；权限失败清空 | 代码审计 + 撤权测试 |
| F-V61-02 | P2（措辞） | 决策页标题仍写“隔离账套” | 改为正式产品措辞 | 页面审计 |
| F-V61-03 | P2（功能缺口） | 数据集页面无分组 | 新增分组 ComboBox（契约 groupable） | 25 集全管线 8/0 |
| F-V61-04 | P3（文档） | 手册导航组名“专业分析”与 GUI「分析」不一致 | 指南改为「分析」/「数据集（25）」 | 手册审计 |
| F-V61-06 | P2（可用性） | 用户反馈字小、弹窗小 | 字号扩到 150%/175%/200%；弹窗随字号放大并提高最小尺寸；登录窗口 960×660 | `DialogSizingTest`、`SettingsAndThemeTest`、正式全量 1350/0 |
| F-V61-07 | P1（权限体验） | 库存权限保存超过 5 分钟只报“需要再次验证”，无自动验证；页面刷新异常可能误报保存失败 | 保存前自动 PIN 验证并 `adoptReverified`；隔离 `notifyPermissionsChanged` 监听器异常 | `SecuritySessionListenerTest`；Trade UI 回归 |

未发现新的 P0 财务/库存/恢复缺陷；未降低任何测试断言。

## 2. 十项审计结论

| 审计 | 结论 | 主要证据 |
|---|---|---|
| P0-01 ZIP 真实性 | PARTIAL→结构 DONE | 206 项；无 test/db/secret；JAR/ZIP 一致；页面冒烟 |
| P0-02 25 数据集 | DONE（25/25 全管线） | 质量测试 8/0；适配器 14/0；权限 3/0 |
| P0-03 财务/商贸 | DONE | 家庭 101、商贸 46、隔离 6、全链金向量 |
| P0-04 安全/权限 | DONE（R7/G0-1 除外） | 106 安全测试；撤权修复；BSG/taint/CVE 门禁 |
| P0-05 恢复 | DONE（磁盘满等除外） | 守卫 12/0；损坏 staging/状态/旧库回退 |
| P0-06 失败注入 | PARTIAL | ACL/崩溃/损坏/busy PASS；磁盘满/WAL NOT_VERIFIED |
| P0-07 稳定性 | 1h PASS；3h NOT_VERIFIED | 57 844 轮、31MB、线程 5、quick_check PASS |
| P0-08 UI/UX | PARTIAL | Fxml 13、按钮 1、GUI 21、现代 5；多 DPI/像素 NOT_VERIFIED |
| P0-09 用户手册 | PASS（简明版） | 菜单/按钮/限制一致；无截图 |
| P0-10 最终候选 | DONE | 两次构建逐字节一致；243/0 provenance；双部署/Unicode PASS |

## 3. 测试汇总（最终候选）

| 套件 | 结果 |
|---|---|
| 正式全量 | **1350 / 0 / 0 / 23 skip** |
| 现代 reactor | **341 / 0 / 0 / 0** |
| 真实窗口 GUI | **21 / 0 / 0 / 0** |
| 恢复守卫 | **12 / 0 / 0 / 0** |
| 现代集成（含撤权） | **5 / 0 / 0 / 0** |
| 25 集全管线 | **8 / 0 / 0 / 0** |
| 真实打印 | **1 / 0**（5 页 PDF） |
| 1h 稳定性 | **57 844 轮 / 31MB / 线程 5 / quick_check PASS** |
| OSV | 37 依赖 **0 漏洞** |
| 许可证 | **37/37 OK；Temurin OK；13 素材 OK** |
| 安全控制 | BSG PASS；G0V2-14 PASS；CVE 门禁 PASS |

## 4. 候选验收

- 两次独立构建 ZIP 逐字节一致；JAR 一致；
- `RC_PROVENANCE_VERIFIED`（243 哈希 / 0 失败，formalSourceDiff=UNCHANGED）；
- ZIP 冒烟：Schema v17、主窗口、自动备份、干净关闭；
- 数据集/智能库存页面在 ZIP 解压目录中实际加载（exit 0）；
- 双部署/备份恢复/损坏库拒绝/坏配置/中文空格路径 PASS；
- 包内 `USER_GUIDE.md` 为 V6.1 对齐版；
- 旧候选归档，未沿用旧哈希。

## 5. 仍需用户/外部

| 项目 | 状态 |
|---|---|
| D 真实家庭账本接入 | NOT APPROVED（未访问） |
| B 有限家庭使用 | 待用户批准 |
| E 残余风险接受 | 待用户 |
| R7-EXC-001 | PENDING_USER_DECISION（未启用） |
| G0-1/Mimosa | BLOCKED（历史保持） |
| 第二 Windows 用户 | BLOCKED（用户不提供） |
| 3h 稳定性 | NOT_VERIFIED（脚本已备） |
| 混合 DPI/多显示器 | NOT_VERIFIED |
| 磁盘满/WAL-SHM 异常 | NOT_VERIFIED |
| 真实打印设备 | 已完成 Microsoft Print to PDF；实体打印机驱动差异需用户台式环境确认 |

## 6. 人工验收

按 `V61_MANUAL_ACCEPTANCE_PLAN.md` 执行 31 项用户操作（T31 为字号/弹窗）；使用新隔离测试账套，
不得使用真实家庭账本。人工验收通过后，才可讨论 `FINAL_RELEASE_APPROVED`。

## 7. 结论

Billing 已从 V6.0 的候选推进为 **可交付人工验收的 V6.1 候选**：
现代工作台/25 数据集/智能库存真实在 ZIP 内，恢复安全缺陷已修复，
权限撤权残留与迟到计算结果已修复，1 小时稳定性、真实打印、许可证/来源/双构建均通过。
2026-11-18 又按用户反馈加入字号 150–200%、弹窗放大和库存权限自动 PIN 验证，
新候选 `465a1d77…` 再次完成双构建一致、243/0 来源核对、双部署/Unicode/页面冒烟与 1350 项全量回归。
未验证/阻塞项已逐项披露，未伪造 PASS；工程完成不等于发行批准。
