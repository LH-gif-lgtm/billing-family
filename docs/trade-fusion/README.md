# Billing × 小管家商贸通 融合工程追踪

- 工程代号：`BILLING-TRADE-FUSION`
- 产品名：**Billing**（不因功能融合改名）
- 分支：`feature/trade-fusion`
- 起始基线：`7fabe5ddcb45f673e11b6a4343d8f8e6177c56b2`
- 日期：2026-11-04
- 当前阶段：**P0/P1-V3 完成；P2 核心 + P2-R 应付/退款 + R3/R4 + F1 盘点/调拨/领料完成；F2/F3 未完成**

本目录只记录“融合工程新增的事实与决策”，不覆盖 `docs/` 下已有的 Billing 家庭版历史文档。
所有结论必须区分：

| 标记 | 含义 |
| --- | --- |
| `OBSERVED` | 直接从旧库、旧文件、旧配置或现有源码观测到 |
| `INFERRED` | 由结构/命名/数据关系推断，未经旧程序操作验证 |
| `NOT_VERIFIED` | 缺少证据，不能当成已实现或已通过 |
| `BLOCKED` | 有明确外部阻塞，当前无法验证 |
| `NOT_STARTED` | 新系统尚未实现 |
| `IN_PROGRESS` | 正在实现 |
| `TESTED` | 有自动化测试证据 |
| `ACCEPTED` | 有验收证据，可交付 |

## 文件索引

| 文件 | 用途 |
| --- | --- |
| `PROJECT_STATUS.md` | 当前真实状态、阶段门禁、已完成/未完成 |
| `PROTECTED_ASSETS.md` | 受保护资产、边界与哈希基线 |
| `DECISIONS.md` | 已接受决策与待决事项索引 |
| `OPEN_ISSUES.md` | 与开发并行的开放问题、默认处理、影响 |
| `LEGACY_ASSET_REGISTER.csv` | **逐项**旧功能登记（473 条） |
| `LEGACY_ASSET_REGISTER.md` | 登记口径、数量核对、证据等级 |
| `LEGACY_COVERAGE_MATRIX.md` | 按模块的覆盖矩阵与缺口 |
| `SYSTEM_REQUIREMENTS_INDEX.md` | 主提示词 T1.1–T1.12 与验收映射 |
| `BASELINE_TEST_REPORT.md` | P0 真实构建/测试证据 |
| `P1_V3_DESIGN.md` | V3 设计审查、边界、事务/恢复/验收 |
| `P1_V3_TEST_REPORT.md` | V3 迁移/幂等/精度/备份/隔离测试证据 |
| `P1_V3_SECURITY_REVIEW.md` | V3 安全审查与扫描局限 |
| `P2_PLAN.md` | P2 纵向闭环依赖与实施计划 |
| `P2_V4_DESIGN.md` | V4 单据/库存/应收/收款设计与状态机 |
| `P2_CORE_TEST_REPORT.md` | V4/V5/V6 核心切片真实测试 |
| `P2_SECURITY_REVIEW.md` | P2 权限/事务/资源边界审查 |
| `P2_R_DESIGN_REVIEW.md` | P2-R 反向业务/应付/退款设计审查 |
| `P2_R_TEST_REPORT.md` | P2-R 应付/付款/退款真实测试 |
| `P2_R_SECURITY_REVIEW.md` | P2-R 安全与数据边界 |
| `P2_R34_TEST_REPORT.md` | R3 订单履约 / R4 调拨真实测试 |
| `P2_R34_SECURITY_REVIEW.md` | R3/R4 安全与数据边界 |
| `P2_R_FINAL_F1_TEST_REPORT.md` | F1 盘点/调拨/领料真实测试 |
| `P2_R_FINAL_F1_SECURITY_REVIEW.md` | F1 安全与保护 |
| `ARCHITECTURE_DECISION_RECORDS/` | ADR：边界、存储、精度、迁移、权限 |
| `evidence/` | 基线摘要、命令输出、哈希等可复核证据 |
| `tools/generate_legacy_register.py` | 从只读旧证据重建逐项登记表 |

## 硬边界

1. 不修改真实家庭账本、`dist/`、`release-personal/`、根 `data/backup/logs/config/`。
2. 不修改旧系统原始目录 `C:\Users\L.L\Desktop\小管家商贸通` 的 112 个原始文件。
3. 不修改 PIN、既有数据库所有权标记、正式发布目录。
4. 不推送远程仓库；所有提交仅在本地 `feature/trade-fusion` 分支。
5. 旧 `.apt`、旧布局二进制、旧专有代码/美术资源不作为新系统实现来源；只使用已提取的
   名称、结构、数据事实与自行编写的现代实现。
