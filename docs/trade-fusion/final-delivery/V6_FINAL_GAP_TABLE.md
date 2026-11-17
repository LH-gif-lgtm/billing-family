# V6.0 终局差距表

- 日期：2026-11-17
- **V6.1 已取代本表**：最终候选见 `V61_FINAL_GAP_TABLE.md`（ZIP `b505f475…`，source `57da5be`）。
- 基线：候选 sourceCommit `0eec14b`、最终 ZIP `468add90…`（JAR `d247724e…`）
- 状态定义：DONE / PARTIAL / BLOCKED / NOT_VERIFIED / OUT_OF_SCOPE
- 原则：不以文档完成代替产品；不伪造 PASS；环境阻塞不扩大为全部阻塞。

## A. 恢复安全与灾难恢复

| ID | 任务 | 状态 | 实现/证据 | 剩余 |
|---|---|---|---|---|
| A1 | 恢复状态机（PREPARING/STAGED/SWITCH_PENDING/SWITCHED/COMMITTED/ROLLED_BACK/RECOVERY_REQUIRED） | DONE | `RestoreState` 持久化状态；`RestoreService` 改造 | — |
| A2 | staging 先校验后切换、原库保留、失败回滚、恢复后连接/会话 | DONE | staging 校验完整性/schema/余额后才改主库；原库 `.replaced_`；失败自动回滚；桌面端要求重启 | 恢复中强杀全阶段矩阵 PARTIAL |
| A3 | 启动守卫：主库缺失但有 `.replaced_`/staging 时不得建空账本 | DONE | `RestoreRecoveryGuard` + `Launcher` 接入；`RestoreRecoveryGuardTest` 8/0/0/0 | 实际断电/强杀未逐阶段执行 |
| A4 | 用户提示 | DONE | 启动阻断消息给出保留文件与人工恢复指引；包内手册第 6 节 | — |
| A5 | 故障注入矩阵 | PARTIAL | 8 个状态/文件矩阵 + 现有备份/损坏/busy 测试；磁盘满 NOT_VERIFIED | 磁盘满、系统重启未安全注入 |

## B. 现代工作台正式产品集成

| ID | 任务 | 状态 | 实现/证据 | 剩余 |
|---|---|---|---|---|
| B1 | 复用已有现代成果 | DONE | 以 add-source 将 `billing-formal-isolated` 生产类编入正式 JAR；dev 启动/引导类排除 | — |
| B2 | 正式入口/导航 | DONE | `NavItem.DATASETS`/`INVENTORY_AI` → `datasets.fxml`/`decision_center.fxml`；正式 ShellController | — |
| B3 | 统一导航 | DONE（按现有模块） | 家庭财务/商贸/财务分析/数据集/智能库存/数据安全/家庭中心/设置 | 未新增独立“经营驾驶舱”页（现有总览承担） |
| B4 | UI/UX | PARTIAL | 正式 CSS/主题、空/错/权限态、加载；深色主题沿用壳级 | 混合 DPI/多显示器未实测 |
| B5 | 正式载荷验证 | DONE | 最终 JAR 17 个现代类 + 2 FXML；ZIP 包内冒烟可打开两个页面 | — |

## C. 25 数据集正式接入

| ID | 任务 | 状态 | 实现/证据 | 剩余 |
|---|---|---|---|---|
| C1 | 25 集逐项契约 | DONE | `ReportCatalog` 25 定义；适配器 25 实现；字段聚合显式 | — |
| C2 | 正式服务/失败关闭 | DONE | 正式订单/库存/成本/资金/往来/决策服务；无 SyntheticWorld 回退 | — |
| C3 | 边界/分页/排序/导出 | DONE（隔离/正式上下文） | 200/201/500/1005 行；25 集 run/export 正式上下文；CSV 写导出目录 | 10000 行压力仅历史/隔离，未在正式 ZIP 内压测 |
| C4 | 权限 | DONE | 无会话/模块/COST/EXPORT/仓库；聚合前过滤；会话绑定 | — |

## D. 智能库存正式集成

| ID | 任务 | 状态 | 实现/证据 | 剩余 |
|---|---|---|---|---|
| D1 | 完整分析能力 | DONE | 安全/补货/预测/误差/调拨/风险/呆滞/资金；引擎 48 测试 | — |
| D2 | 临时参数 | DONE | `NON_PRODUCTION_PROVISIONAL_PARAMETERS`；页面显示版本/来源 | Q9 未正式化 |
| D3 | 决策采纳边界 | DONE | 计算只读；采纳仅采购草稿；无自动下单/付款/调拨 | — |
| D4 | 金向量 | DONE | A–H 11/0 + 引擎 37；独立预期 | — |

## E. 统一业务/权限/财务一致性

| ID | 任务 | 状态 | 证据 |
|---|---|---|---|
| E1 | 全业务链 | DONE（隔离） | `FormalFullChainAcceptanceTest` 3/0；21 项真实窗口 GUI |
| E2 | 财务一致性 | DONE（隔离） | 借贷平衡、库存=流水、成本池、AR/AP、退货/冲销、重启 |
| E3 | 权限/会话统一 | DONE | `PermissionMatrixAcceptanceTest` 3/0；适配器会话加固 D49-01 |

## F. Windows 环境可靠性

| ID | 任务 | 状态 | 证据/剩余 |
|---|---|---|---|
| F1 | 第二 Windows 用户 | BLOCKED | 用户明确不提供；沙箱双部署/ACL/Unicode PASS；真实双用户未验 |
| F2 | DPI/分辨率 | PARTIAL | 系统 150% 实测；ZIP 冒烟在 100/125/150/175/200% 缩放参数下 exit 0；混合多显示器 NOT_VERIFIED |
| F3 | 实机打印 | DONE | 真实 A4 多页报表经 Microsoft Print to PDF 输出 PDF（5 页）；分页/页眉页脚测试 PASS |
| F4 | 长时间运行 | PARTIAL | 100 轮短时 + 5000 轮扩展：0MB/线程 5→5；1h/3h 未执行（NOT_VERIFIED） |
| F5 | 磁盘/异常退出 | PARTIAL | 损坏/无效根/busy/备份损坏/错误确认/恢复中断矩阵；磁盘满 NOT_VERIFIED |

## G. 安全治理

| ID | 任务 | 状态 | 证据/剩余 |
|---|---|---|---|
| G1 | R7/例外 | PARTIAL | BSG 控制套件 PASS；R7-EXC-001 仍 `PENDING_USER_DECISION`，未启用 |
| G2 | G0-1/Mimosa | BLOCKED | 历史保持；独立 taint/Semgrep 补偿 PASS；不得称 Mimosa PASS |
| G3 | CVE | PARTIAL | OSV 37 运行时依赖 0 漏洞；本地周任务存在；远程 CI 未建立 |
| G4 | 非 Java 门禁 | DONE | BSG 对 Java/SQL/FXML/PS/JSON/YAML 控制；提交实测 BSG_OK |

## H. 素材/文档/发行完整性

| ID | 任务 | 状态 | 证据/剩余 |
|---|---|---|---|
| H1 | 13 PNG | DONE | 用户确认 ChatGPT 生成；哈希/尺寸/用途核对；`USER_CONFIRMED_AI_GENERATED`；LicenseAudit ASSETS OK |
| H2 | 用户手册 | DONE | `CANDIDATE_USER_GUIDE.md` 更新为 V6（含 25 集/智能库存/临时参数/恢复） |
| H3 | 最终 ZIP | DONE（候选） | ZIP `468add90…`，206 项；JAR `d247724e…`；Temurin 21.0.13；Schema v17；37 依赖 |
| H4 | 发行验收 | DONE（候选） | 两次构建一致；双部署/中文空格/启动/重启/备份/恢复/损坏拒绝 PASS；真实账本未触碰 |

## 总状态

- **DONE**：A1/A2/A4、B1/B2/B3/B5、C1/C2/C4、D1–D4、E1–E3、F3、G4、H1–H4。
- **PARTIAL**：A3/A5（强杀/磁盘）、B4（多 DPI）、C3（10000 行正式压测）、F2/F4/F5、G1/G3。
- **BLOCKED**：F1（真实第二用户）、G2（G0-1）。
- **NOT_VERIFIED**：混合 DPI、1h/3h 长时、磁盘满、恢复全阶段强杀、远程 CVE CI。
- 结论：`ENGINEERING_COMPLETE`（当前授权范围），`RELEASE_CANDIDATE_PARTIAL`；
  `FORMAL_USER_DATA_ACCESS=DISABLED`，`FINAL_RELEASE=PENDING_USER_APPROVAL`。
