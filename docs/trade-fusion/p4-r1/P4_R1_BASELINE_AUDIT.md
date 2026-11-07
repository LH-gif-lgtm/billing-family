# P4_R1_BASELINE_AUDIT

- 起始 HEAD：`01316e784c29afad1f49810d9dc125d898e4f404`
- 分支：`feature/trade-fusion-p4-ui`（本轮未新建独立分支，避免与未提交 P4 文档分离）
- Schema：V12，82 表
- 工作区：仅既有未跟踪目录
- 技术栈：Java 21.0.11 / JavaFX 21.0.12 / SQLite 3.53.4.0 / JUnit 5.12.2
- 现有商贸 UI：只读工作台（7 Tab）
- 现有商贸服务：75 个 Java 类
- 历史测试：1125 / 0 / 0 / 2

## 发现

1. `biz_operator.identity_id` 已存在，但无唯一约束；绑定需在事务内做唯一性检查。
2. `TradeOperatorRepository` 只有 `findById/findByCode`，没有按 identity 查询。
3. 现有 `TradeOrderService.approve` 只校验 AUDIT 权限，未强制“审核人 != 制单人”。
4. 现有 `TradeOrderFulfillmentService.receive` 会创建单据、提交、审核、过账，事务完整。
5. 现有商贸 UI 没有写操作，也没有身份绑定入口。
6. `AppServices` 未装配 TradeServices；工作台通过 `TradeServices.create(database)` 惰性装配。

## 本轮实际改动

- 新增 `TradeIdentityService`
- `TradeOperatorRepository.findByIdentityId/listAll`
- `TradeMasterDataService.createUnit/createGoods/createParty/createFundAccount`
- 工作台新增“绑定当前身份”按钮
- 新增 `TradeIdentityServiceTest`、`TradeMasterDataCrudTest`

## 未改动

- V1–V12 Schema
- 真实账本/发行物/旧 MDB
- 采购/销售/库存/凭证服务
- 原 1125 项测试

```text
P0：PASS
```
