# R4_OPEN_ISSUES

## P0（阻断生产迁移）

| ID | 问题 | 证据 | 影响 | 根因 | 状态 | 需要用户提供 |
|---|---|---|---|---|---|---|
| P0-01 | 23/25 主体关系未确认，编码语义冲突 | 88 个 23 编码在 25 中仅 13 个同名同角色；商品 9/48 | 不能合并/承接期初 | 编码复用/主数据重编号 | UNKNOWN/CONFLICT | 是否同一经营主体 |
| P0-02 | 25 付款为 0，23 仅 6 笔 | `R4_B_PAYMENT_FORENSICS.md` | 应付 330,478.70 不能认定 | D+G | BLOCKED | 付款流水/银行回单 |
| P0-03 | 25 期初记录 0，是否承接 23 未确认 | `R4_C_OPENING_BALANCE_GAPS.csv` | 期初/权益不确定 | 账套关系未定 | BLOCKED | 期初确认 |
| P0-04 | 发票级核销无原始分配表 | `R4_C_AR_ALLOCATION.csv` | FIFO 为重建，不是原核销 | 旧系统按客户结算 | PARTIAL | 接受余额级/FIFO，或提供核销 |
| P0-05 | 48 个附件 0 业务关联 | `R4_D_ATTACHMENT_LINK_MATRIX.csv` | 凭证附件链缺失 | 48 个均为模板/版式 | BLOCKED | 实际凭证附件目录 |
| P0-06 | 会计制度/科目/税率未 CONFIRMED | `R4_E_POLICY_BLOCKER_REGISTER.csv` | 不能出正式报表 | 无充分书面依据 | BLOCKED | 制度/税率/核定 |
| P0-07 | 生产备份/恢复未演练 | `R4_F_BACKUP_RESTORE_REPORT.md` | 生产失败不可证明可恢复 | 仅 staging | NOT_VERIFIED | 生产路径/窗口 |
| P0-08 | 生产迁移未授权 | 本轮约束 | 不能执行 | 未获授权 | BLOCKED | 书面授权 |

## P1（完整性/可追溯）

| ID | 问题 | 状态 |
|---|---|---|
| P1-01 | 旧操作员未映射，统一 SYS_MIGRATION | PARTIAL |
| P1-02 | 旧审计日志未迁移 | PARTIAL |
| P1-03 | 成本层/FIFO 未重建 | BLOCKED |
| P1-04 | 25 客户/供应商编码重编号，需人工映射 | OPEN |
| P1-05 | 23 的 225 未收/225 多收未定位到具体客户原因 | PARTIAL |
| P1-06 | 旧报表 690/491,264 为缓存 | CLARIFIED |
| P1-07 | 23 的 4 个商品/25 的 18 个新增客户范围未确认 | OPEN |
| P1-08 | ETL 为 Python 参考实现，未接 Java 产品 | OPEN |

## P2（质量/精度）

| ID | 问题 | 状态 |
|---|---|---|
| P2-01 | 退货负数已转正/翻方向 | MITIGATED |
| P2-02 | 零金额单据 10 张 | MITIGATED |
| P2-03 | 未审单据 3 张 | ACCEPTED |
| P2-04 | 账户类型按名称推断 | INFERRED |
| P2-05 | 单位换算方向未确认 | OPEN |
| P2-06 | disc 字段语义未确认 | OPEN |

## P3（流程）

| ID | 问题 | 状态 |
|---|---|---|
| P3-01 | 磁盘满/强杀未测试 | NOT_VERIFIED |
| P3-02 | 多线程同进程未测试 | NOT_VERIFIED |
| P3-03 | 生产切换审批未建立 | OPEN |
| P3-04 | 法定报表/税务申报未实现 | BLOCKED |
