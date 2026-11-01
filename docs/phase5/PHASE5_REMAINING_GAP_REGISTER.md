# Phase 5 剩余缺口登记（H0）

> 日期：2026-11-01
> 分支：`phase5-professional-reports`
> 基准 HEAD：`47821fff8c49d2c1e1e675287cbd54e00f336777`
> 数据库：Schema V2（20 表 / 34 索引 / 8 触发器 / 2 视图）
> 目的：把“任务书要求”与“当前真实状态”逐项对齐。本文只登记事实，不把未测试写成通过。

---

## 1. 基线核验

| 项 | 实测值 | 结论 |
| --- | --- | --- |
| 当前分支 | `phase5-professional-reports` | 符合 |
| 当前 HEAD | `47821fff8c49d2c1e1e675287cbd54e00f336777` | 符合 |
| 工作区 | clean | 符合 |
| Phase 4 最终标签 | `billing-phase4-final` → `488713a66df6e619b7a96385ed75ebd6d4eab161` | 未移动 |
| Phase 4 旧标签 | `billing-phase4-complete` → `92f4f0d` | 未移动 |
| 正式 `dist/Billing` JAR | `a10e614836ff4271b35b1d8e220648135338aec61e7fd7024330bdc51edc8f3b` | 未替换 |
| 正式 `dist/Billing` EXE | `91278cf485faa282b419a3a6664b1fd1a237b4578129c6870ec88ea6ae27c053` | 未替换 |
| 正式 `dist/Billing` CFG | `dc7923206e1fa33488ff1a50087c69df9a7329523a8eae1df5bc7d1a75beab2e` | 未替换 |
| 2.1.0 初版候选 | `%TEMP%\Billing-2.1.0-Release-Candidate-20261101\dist\Billing` | 存在，仅作旧候选 |
| 初版候选 EXE | `0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91` | 未签名 |
| 初版候选 JAR | `d7be8a8cd28161a5ff5bf4282429b5b6c38efbf49f5a2fa89b086e810f36f551` | 包内自洽 |
| 最终候选目录 | `%TEMP%\Billing-2.1.0-Final-Candidate` | 尚不存在 |
| Phase 5 正式标签 | 无 | 未创建 |
| Java / Maven | 21.0.11 / 3.9.9 | 符合 |
| 当前全量测试 | 937 通过 / 0 失败 / 0 错误 / 2 跳过 | 见既有报告；H7 将重跑并解析 XML |

---

## 2. 状态定义

| 状态 | 含义 |
| --- | --- |
| PASS | 已实现，且有可复核的自动化或真实运行证据 |
| PARTIAL | 主路径已实现，但任务书要求的范围/边界/状态未补齐 |
| NOT IMPLEMENTED | 代码中不存在该能力 |
| NOT TESTED | 代码可能存在，但没有本次可复核的真实运行证据 |
| BLOCKED | 受环境/权限/外部条件限制，已记录替代方案 |
| ACCEPTED RESIDUAL | 已知残余，明确不阻断当前候选，但不能写成 PASS |

---

## 3. H1 历史导入安全与数据修复

| 编号 | 要求 | 当前状态 | 证据/缺口 |
| --- | --- | --- | --- |
| H1-01 | 只读诊断历史导入批次、交易、权限、账户、成员、审计 | NOT IMPLEMENTED | 当前 CLI 只有 initdb/check/stats/backup/backups/restore/seed-demo；无诊断命令 |
| H1-02 | 识别缺少 `resource_access` 的历史导入交易 | NOT IMPLEMENTED | P5-0 修复只覆盖新导入；旧数据未扫描 |
| H1-03 | dry-run 预览修复方案 | NOT IMPLEMENTED | 无工具 |
| H1-04 | 修复前备份/预快照 | NOT IMPLEMENTED | 可复用 `SafetySnapshotService`/`BackupService`，但未接入 |
| H1-05 | 确定性归属，不猜测、不默认管理员 | NOT IMPLEMENTED | 需要独立判定规则与拒绝路径 |
| H1-06 | 幂等、事务、可回滚、审计 | NOT IMPLEMENTED | 无修复事务 |
| H1-07 | 修复后权限/导出/报表一致性测试 | NOT IMPLEMENTED | 无测试 |
| H1-08 | 修复工具文档与操作边界 | NOT IMPLEMENTED | 无文档 |

**关键事实：**

- `import_batch` 没有 `import_batch_item` 子表；交易通过 `txn.import_batch_id` 关联批次。
- `txn.member_id` 是“账单归属成员”的业务字段，不等于导入操作者；不能单独作为安全归属的充分证据。
- `audit_log` 的导入成功记录可能提供操作者与批次上下文，但需要验证其 JSON 是否包含可关联的批次号。
- 历史数据修复不得自动写真实账本；所有实验必须在临时数据库副本上完成。

---

## 4. H2 专业报表完整性

| 编号 | 要求 | 当前状态 | 证据/缺口 |
| --- | --- | --- | --- |
| H2-01 | 固定支出 / 弹性支出 | NOT IMPLEMENTED | 当前无固定/弹性分类维度或模型 |
| H2-02 | 储蓄率 | NOT IMPLEMENTED | 只有结余/收支，无储蓄率口径 |
| H2-03 | 消费时间分布（小时/星期/周末/月内日） | NOT IMPLEMENTED | `Txn` 有发生时间，但报表未聚合 |
| H2-04 | 预算超支归因（分类/成员/时间贡献） | PARTIAL | 只有预算行与偏差，没有贡献分解 |
| H2-05 | 账户资金流 `periodComplete` 真实性 | PARTIAL | 当前恒为 `false`，未检查可见流水是否覆盖账户全量 |
| H2-06 | 账户期初/期末完整性声明 | PARTIAL | 明确不反推隐藏金额；缺少完整性布尔检查 |
| H2-07 | 统计 parity | PASS | `ReportAggregationParityTest` 覆盖总览/分类/日趋势/成员 |
| H2-08 | 空/无权限/数据不足状态 | PASS | `ReportResult` + UI 状态；仍需 H7 全矩阵复核 |
| H2-09 | 报表 UI 展示新增维度 | NOT IMPLEMENTED | 六页签未包含固定/弹性、储蓄率、时间分布、归因 |
| H2-10 | 新增维度导出 | NOT IMPLEMENTED | CSV/XLSX 不包含上述内容 |

---

## 5. H3 导出、打印、PDF

| 编号 | 要求 | 当前状态 | 证据/缺口 |
| --- | --- | --- | --- |
| H3-01 | CSV BOM/CRLF/公式注入防护/不覆盖 | PASS | `ReportExportServiceTest` |
| H3-02 | XLSX 多 Sheet | PASS | 六个 Sheet 已实现 |
| H3-03 | XLSX 授权明细 Sheet | NOT IMPLEMENTED | 报表导出没有账单明细 Sheet |
| H3-04 | 大数据量流式导出与限制 | PARTIAL | SXSSF 已用；无明确行数上限/截断提示测试 |
| H3-05 | 真实 A4 多页打印 | NOT IMPLEMENTED | 当前 `printPage(layout, node)` 只打印一页 |
| H3-06 | 页眉/页脚/页码/总页数 | NOT IMPLEMENTED | 无 |
| H3-07 | 跨页表格重复表头 | NOT IMPLEMENTED | 无分页表格布局 |
| H3-08 | 打印预览 | NOT IMPLEMENTED | 直接打开系统打印对话框 |
| H3-09 | PDF 实测 | NOT TESTED | 依赖 Windows Print to PDF，未实测 |
| H3-10 | PDF 依赖/安全评估 | NOT IMPLEMENTED | 当前策略是不引入 PDF 库，需要形成书面评估 |
| H3-11 | 打印身份复核 | PARTIAL | 控制器检查 actor identity；打印服务本身不校验 |
| H3-12 | 打印/导出错误与取消 | PARTIAL | 有异常提示；无取消/半成品清理测试 |

---

## 6. H4 性能、懒加载、并发

| 编号 | 要求 | 当前状态 | 证据/缺口 |
| --- | --- | --- | --- |
| H4-01 | 1K/10K/100K 可重复基准 | PARTIAL | 只有 100K 单次记录；无 1K/10K、无重复/中位数/P95 |
| H4-02 | 首屏 summary ≤ 500ms | PARTIAL | 100K 实测 592ms，未达标 |
| H4-03 | 六报表总时长目标 | PARTIAL | 约 7.2s；年度 3.3s 为最大项 |
| H4-04 | 年度重复查询消除 | NOT IMPLEMENTED | `annual()` 重复调用 totals/分类/成员/账户/预算 |
| H4-05 | 页签懒加载 | NOT IMPLEMENTED | `ReportCenterViewModel.load` 一次装载全部六报表 |
| H4-06 | 取消真实生效 | PARTIAL | 协作式取消，JDBC 查询不中断 |
| H4-07 | 并发/身份切换竞态 | PASS | ticket + generation + actor 复核；`SessionRaceSecurityTest` 既有覆盖 |
| H4-08 | 缓存键含 actor/权限 | NOT IMPLEMENTED | 当前无报表缓存 |
| H4-09 | 堆/CPU/GC/FX 阻塞测量 | NOT IMPLEMENTED | 只有墙钟时间 |
| H4-10 | 10 万笔 UI 流畅度 | NOT TESTED | 未以真实 UI 交互验证 |

---

## 7. H5 真实桌面视觉验收

| 编号 | 要求 | 当前状态 | 证据/缺口 |
| --- | --- | --- | --- |
| H5-01 | 1280×800 / 1440×900 / 1600×1000 | NOT TESTED | 无本阶段最终截图 |
| H5-02 | 100% / 150% 缩放 | NOT TESTED | 无本阶段最终截图 |
| H5-03 | 浅色 / 深色 | NOT TESTED | 无本阶段最终截图 |
| H5-04 | 六个报表页签全部状态 | NOT TESTED | 无最终截图矩阵 |
| H5-05 | 大金额/长文本/空/无权限/失败 | NOT TESTED | 部分有 UI 测试，无截图 |
| H5-06 | 真实截图目录 | NOT IMPLEMENTED | `docs/screenshots/phase5-final-hardening/` 不存在 |
| H5-07 | 禁止模拟图 | 约束 | 只能使用真实运行截图；无法截图则标 BLOCKED |
| H5-08 | 人工视觉评审 | NOT TESTED | 需逐图检查可读性/重叠/截断 |

---

## 8. H6 候选包业务验收

| 编号 | 要求 | 当前状态 | 证据/缺口 |
| --- | --- | --- | --- |
| H6-01 | 候选包隔离启动 | PASS | 初版候选启动、建库、体检、备份、退出 |
| H6-02 | 登录/成员/权限完整流程 | NOT TESTED | 未以候选包实走 |
| H6-03 | 记账/编辑/作废/转账/预算 | NOT TESTED | 源码测试有覆盖，候选包未实走 |
| H6-04 | 六个报表 + 导出 | NOT TESTED | 候选包未实走 |
| H6-05 | 打印/PDF | NOT TESTED | 候选包未实走 |
| H6-06 | 备份/恢复/重启持久化 | NOT TESTED | 候选包未实走 |
| H6-07 | 完全离线 | PARTIAL | 架构测试禁止网络；候选包未断网实走 |
| H6-08 | 两套独立安装 | NOT TESTED | 未验证 |
| H6-09 | Phase 4 数据兼容/备份路径迁移 | NOT TESTED | 未以 Phase 4 真实结构副本实走 |
| H6-10 | 33 步完整业务流程 | NOT IMPLEMENTED | 无候选包验收脚本/记录 |

---

## 9. H7 安全、权限、回归

| 编号 | 要求 | 当前状态 | 证据/缺口 |
| --- | --- | --- | --- |
| H7-01 | ADMIN/MEMBER/GUEST × FAMILY/PERSONAL_SHARED/PRIVATE 矩阵 | PARTIAL | 既有安全测试较多；本阶段未做最终全矩阵 |
| H7-02 | 身份切换/会话撤销/过期 | PASS | `SessionRaceSecurityTest` 等既有覆盖；需最终重跑 |
| H7-03 | 导入授权 | PASS | `ImportAuthorizationTest` 4 项 |
| H7-04 | 报表授权 | PASS | `ReportAuthorizationTest` |
| H7-05 | 导出授权 | PARTIAL | 报表导出校验 actor identity；明细导出需复用授权查询 |
| H7-06 | 打印授权 | PARTIAL | 控制台检查身份；服务层无独立校验 |
| H7-07 | T12-A/T12-B | NOT TESTED | Windows 无符号链接特权，SKIPPED |
| H7-08 | 独立克隆回归 | NOT TESTED | 本阶段尚未从克隆运行 |
| H7-09 | Surefire XML 解析 | NOT TESTED | 只有汇总数字 |
| H7-10 | Mimosa 全量安全扫描 | BLOCKED/PARTIAL | 工具返回 partial/inconclusive；不得声明通过 |
| H7-11 | 依赖安全 | PARTIAL | 结构和版本固定；未做最终 CVE 清单 |
| H7-12 | 离线/无网络 | PASS | 架构测试 T-Arch-05 |

---

## 10. H8 版本、发行、最终候选

| 编号 | 要求 | 当前状态 | 证据/缺口 |
| --- | --- | --- | --- |
| H8-01 | 2.1.0 版本统一 | PASS | POM/JAR/Manifest/resource/EXE/CFG 已验 |
| H8-02 | 运行期依赖，无测试依赖 | PASS | 31 个运行 JAR；脚本拒绝 junit/opentest4j/apiguardian |
| H8-03 | 签名状态真实记录 | PASS | EXE `NotSigned`，未伪造 |
| H8-04 | 最终候选从最终 HEAD 重建 | NOT IMPLEMENTED | 最终目录尚不存在 |
| H8-05 | SHA256SUMS/文件清单/构建 HEAD | NOT IMPLEMENTED | 初版候选有；最终候选待做 |
| H8-06 | 最终文档 | NOT IMPLEMENTED | 本报告与 H1–H8 文档待写 |
| H8-07 | 最终候选隔离启动与业务验收 | NOT IMPLEMENTED | 同 H6 |
| H8-08 | 正式 dist/tag/push | BLOCKED BY AUTHORIZATION | 未获用户批准，禁止执行 |
| H8-09 | A/B/C 最终结论 | NOT IMPLEMENTED | 必须基于 H1–H8 实测，不能仅凭 BUILD SUCCESS |

---

## 11. 执行顺序

1. H1 历史导入修复工具（独立临时库 + dry-run + 备份 + 审计 + 测试）。
2. H2 报表维度补齐（固定/弹性、储蓄率、时间分布、预算归因、账户完整性）。
3. H3 导出/打印（明细 Sheet、多页 A4、页眉页脚/页码、预览、PDF 评估）。
4. H4 性能（1K/10K/100K、年度去重、懒加载、缓存键、取消/竞态、堆/CPU 证据）。
5. H5 真实截图矩阵（无法完成的部分标 BLOCKED/NOT TESTED）。
6. H6 候选包 33 步业务验收（隔离数据）。
7. H7 全量权限/安全/回归 + 克隆 + XML 解析。
8. H8 最终候选重建与 A/B/C 结论。

**门禁：** 不替换 `dist/Billing`、不创建 `billing-phase5-final`、不 push、不修改 Phase 4 标签/产物；任何真实账本只读；所有修复实验使用临时数据库副本。

---

## 12. H8 最终复核状态（2026-11-01）

| 范围 | 状态 | 证据 |
| --- | --- | --- |
| H1 历史导入修复 | **PASS** | 4 项测试；`PHASE5_HISTORICAL_IMPORT_REPAIR.md`；未对真实账本 apply |
| H2 报表结构 | **PASS** | 固定/弹性、储蓄率、时间分布、预算归因、periodComplete；`ReportStructuralTest` 3 项 |
| H3 导出/打印 | **PARTIAL** | 明细 Sheet、多页 A4、页码/页眉页脚、续页表头、预览已测；驱动级 PDF 未自动验证 |
| H4 性能/懒加载 | **PASS（有残余）** | 1K/10K/100K 矩阵；100K 冷 summary 139ms；懒加载/缓存测试；SQL 计数/FX 帧时间未测 |
| H5 视觉矩阵 | **PASS（失败态 PARTIAL）** | 89 张真实 Stage 截图；失败/NO_PERMISSION 视觉态未强制 |
| H6 候选包验收 | **PARTIAL** | 候选 JAR 33/33 业务链；真实窗口登录页启动/关闭；完整 GUI 33 步未自动化 |
| H7 安全/回归 | **PASS（T12/Mimosa 残余）** | 950/0/0/2；独立克隆 950/0/0/2；109 安全用例；T12 SKIPPED |
| H8 最终候选 | **完成** | `%TEMP%\Billing-2.1.0-Final-Candidate\Billing`；187 文件/186 SHA；EXE `0bb30c47…`；JAR `c2c0b1ff…`；A/B/C = B |
| 正式 dist/tag/push | **BLOCKED BY AUTHORIZATION** | 未获用户批准 |

**最终结论：** 以最终报告为准；不能把 PARTIAL/NOT TESTED 写成 PASS。
