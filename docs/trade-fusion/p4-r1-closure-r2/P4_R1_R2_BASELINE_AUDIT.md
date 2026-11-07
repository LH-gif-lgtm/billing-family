# P4_R1_R2_BASELINE_AUDIT

- 日期：2026-11-07
- 分支：`feature/trade-fusion-p4-r1-closure`
- 起始 HEAD：`107160eef0eb469ac38143088ee5faf51cd522d6`
- Schema：V13 / 82 表（本轮未升级 Schema）
- Java：21
- JavaFX：21.0.12
- 数据库：SQLite 3.53.4.0
- 构建：Maven 3.9.9 / JUnit 5.12.2

## 1. 起始状态

工作区仅存在用户原有未跟踪目录：

```text
billing-acceptance/
docs/merge-analysis/
docs/project-cleanup/
```

未发现已跟踪源码的未提交修改。本轮从该干净基线开始。

## 2. 起始能力

上一轮已经有：

- `TradeIdentityService` 可信身份绑定。
- `TradeMasterDataService` 新增单位/商品/SKU/供应商/仓库。
- `TradeOrderService` 创建、提交、审核、自审阻断。
- `TradeOrderFulfillmentService` 分批收发货。
- `TradeWorkbenchController` 7 个只读页签 + 新增/提交/审核/入库对话框。
- V13：`biz_operator.identity_id` 唯一索引，订单提交/审核留痕列。

上一轮诚实状态：`PARTIAL / GUI_NOT_VERIFIED`。

## 3. 本轮审计结论

缺口确认：

- 基础资料没有编辑、停用、详情。
- 采购订单没有草稿编辑、详情、筛选、真实分页。
- 没有独立采购审核页与退回流程。
- 没有在真实 JavaFX 登录窗口中完成 A/B 双身份审核。
- 没有验证三次部分收货后的库存/成本/应付 GUI 对账。
- 没有真实 JavaFX E2E 与截图。

## 4. 本轮边界

- 不新增 Schema。
- 不执行生产迁移。
- 不写真实账本。
- 不修改 `data/`、`dist/`、`release-personal/`、旧 MDB。
- 不 push、不 reset --hard、不 clean 用户未跟踪目录。
- 不开发销售出库、收付款、退款、正式凭证 UI、税务与法定报表。

## 5. 审计命令

```bash
git rev-parse HEAD
git branch --show-current
git status --porcelain=v1
sha256sum release-personal/Billing/Billing.exe \
          release-personal/Billing/app/billing.jar \
          dist/Billing/Billing.exe \
          dist/Billing/app/billing.jar \
          dist/Billing/data/billing.db \
          data/billing.db
```

## 6. 结论

```text
基线读取：PASS
Schema 稳定性：V13 未改
保护资产起始值：6/6 与历史基线一致
```
