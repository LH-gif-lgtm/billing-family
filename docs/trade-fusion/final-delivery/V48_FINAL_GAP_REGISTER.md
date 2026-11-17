# V4.8 最终差距登记与完整性审计

- 日期：2026-11-17；基线 HEAD：`157fe80`（V4.7 提交）之后的 V4.8 提交
- 性质：诚实登记；状态 VERIFIED / PARTIAL / BLOCKED / NOT_VERIFIED / OUT_OF_SCOPE

## 1. 完整性审计（P13 十六项）

| # | 检查项 | 结论 | 依据 |
|---|---|---|---|
| 1 | 两个启动入口争用正式角色 | 否 | 正式 `BillingApplication`；候选 `UnifiedIsolatedApp` 为 dev（标签 ISOLATED_INTEGRATION_CANDIDATE，不进入发行物） |
| 2 | 两个身份系统 | 否 | 全部复用 `AppServices.authenticationService`（候选同一服务，隔离库） |
| 3 | 两个库存事实来源 | 否 | 唯一 `TradeStockRepository`/`TradeCostService`；决策/报表只读派生 |
| 4 | 两个成本算法 | 否 | 唯一 `TradeCostService`（MAVG/FIFO，D-08 已批）；智能库存只读成本池 |
| 5 | 两个凭证状态机 | 否 | 唯一 `TradeVoucherService` 生命周期 |
| 6 | 权限只在 UI 控制 | 否 | 服务边界 `require/requireExport/access.can` 二次校验；负例测试 |
| 7 | SyntheticWorld 自动回退 | 否 | 候选/适配器零引用；合成壳为显式演示模块并标注 |
| 8 | 报表字段语义回归 | 否 | V4.6 显式聚合 + 25 集契约测试沿用 |
| 9 | 页面缓存泄露 | 否（已定义刷新策略） | onShow 刷新；撤权重建；见跨模块文档 §5 |
| 10 | 恢复后旧连接 | 否 | 正式恢复流程关闭旧连接（V3 证据）；候选重开账本重新认证 |
| 11 | 数据集与页面统计不一致 | 否 | 同源服务；跨模块测试断言（数据集 2 行 = 首页待办 2） |
| 12 | 未验证的业务按钮 | 部分 | 正式工作台按钮由历史 GUI E2E 覆盖（本轮未整套重跑）；候选新增按钮（导航/重算/采纳/解释）均 Stage 验证 |
| 13 | UI 成功但未持久化 | 否（本轮新增路径已验） | 候选重启持久化测试；正式服务事务 |
| 14 | 提交失败但 UI 显示成功 | 否 | 候选采纳/计算失败均显示失败原因；正式服务异常传播 |
| 15 | 业务异常被静默吞掉 | 否 | 页面加载失败可见；适配器 translate 映射错误码 |
| 16 | 正式数据源误连接路径 | 否 | 候选显式隔离目录；真实账本路径不可达（bootstrap 只接受显式目录） |

## 2. 差距登记

| 编号 | 项目 | 状态 | 影响 | 解除方式 |
|---|---|---|---|---|
| G48-01 | 候选事件实时推送（正式写入 → 已打开页面的自动刷新） | PARTIAL（onShow 策略） | 同页停留期间数据不自动更新 | 如需实时：接入正式事件机制（不建新总线），V4.9 |
| G48-02 | 深色主题严格接入候选 | PARTIAL（壳级内联） | 视觉一致性 | 接入正式 ThemeManager，V4.9 |
| G48-03 | 正式 `TradeGuiE2ETest` 全套重跑 | NOT_VERIFIED（本轮） | 正式 GUI 证据为历史 | 主源码未变；如需重跑，解除受保护文件本地修改（用户决定） |
| G48-04 | 长时运行/内存泄漏 | NOT_VERIFIED | 稳定性 | V4.9 专项 |
| G48-05 | 多用户/DPI | BLOCKED（环境） | 真实 Windows 多用户 | 需第二 Windows 用户/真实 DPI 环境 |
| G48-06 | 25 数据集入正式载荷 | BLOCKED（审批） | 正式发布入口 | B1/C 审批 + 载荷变更流程 |
| G48-07 | 决策参数正式化（Q9） | BLOCKED（用户决策） | 生产决策 | 用户批准 |
| G48-08 | 决策追溯持久化 | OUT_OF_SCOPE（正式侧） | 重启后决策历史丢失 | 正式载荷审批后持久化 |
| G48-09 | 正式 ZIP/MSI 重建 | OUT_OF_SCOPE（V4.9） | 发行 | V4.9/V5.0 |
| G48-10 | 真实 MDB 迁移 | OUT_OF_SCOPE（用户已确认） | — | 保留代码/文档，未来重新授权 |

## 3. 状态复核（与磁盘一致）

- `FORMAL_USER_DATA_ACCESS = DISABLED`（本轮未读真实账本；候选只开显式隔离目录）
- `PRODUCTION_FINANCIAL_WRITES = PROHIBITED`（无正式财务写入；隔离草稿仅测试）
- `REAL_MDB_MIGRATION = OUT_OF_SCOPE`（未触碰）
- `FINAL_RELEASE = PENDING_USER_APPROVAL`（未规划发行）
- `B1 = PENDING_USER_DECISION` / `GATE0 = NOT_APPROVED`（未变化）
- Q9：临时参数（NON_PRODUCTION_PROVISIONAL_PARAMETERS）保持，未升级

## 4. 测试数字（实测，禁止相加历史）

- 全 reactor：**322 / 0 / 0 / 0**（UI Kit 2 + 引擎 48 + 集成 186 + formal-isolated 38 + 原型 48），
  `P5_PROTOTYPE_STAGE=true`，2026-11-17（`build/v48-reactor.log`）。
- 正式模块：主源码零变更 → 1297+ 历史证据沿用（未重跑全量，如实记录）。

## 5. 下一阶段（V4.9 入口条件）

1. G48-01/02/04 可自主推进（事件推送/主题/长时运行）；
2. G48-03 需用户决定受保护文件处置；
3. G48-05 需环境；G48-06/07 需审批；G48-08/09 在批准后实施。
