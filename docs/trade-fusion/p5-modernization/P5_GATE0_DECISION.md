# P5 Gate 0 当前决策（R3，2026-11-09）

历史 R1/R2 判定仍保留在原文件；本文件给出 R3 后的唯一当前判定，证据见 `p5-0-r3/`。

| 门禁 | 当前状态 | 理由 |
|---|---|---|
| `FINANCIAL_AUTH_REMEDIATION` | `PARTIAL` | 旧报表读入口和 GUI 成本显示点已修；原始成本 Service 读 API 与工作台其他全局统计仍需统一权限分层审计 |
| `NEGATIVE_SECURITY_TESTS` | `PASS`（已实现入口范围） | 真实会话、隔离库 A–G 矩阵、撤销、切换、无会话、冒用；不存在的导出/分页接口未伪报通过 |
| `WEIGHTED_FIFO_DEFINITION` | `CONFIRMED`（需求取消） | P5 采用现有 `MOVING_AVERAGE`，`weighted_fifo` 移出交付范围 |
| `COST_COMPATIBILITY` | `PASS`（现有口径） | 现有默认值已是 `MOVING_AVERAGE`，兼容读取 FIFO 分录，无需迁移或重算 |
| R3 Mimosa deep | `NOT_VERIFIED` | 当前会话无可用接口/命令；历史扫描不能代替当前代码 |

**`COST_GATE=PASS`、`SECURITY_GATE=PARTIAL`、`GATE_0=BLOCKED`**。P5 正式报表和智能库存读取仍需先补足统一授权边界，并对当前代码复核独立扫描证据。
