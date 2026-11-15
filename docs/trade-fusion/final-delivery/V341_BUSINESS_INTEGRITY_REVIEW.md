# V3.4.1 商贸财务完整性复核

- 日期：2026-11-15；基线：HEAD `0839a17`（应用源码自 `1291d45` 起未变更）
- 方法：不重复全量回归；按 `git diff 1291d45..HEAD -- src/main pom.xml` = 0 行为依据，
  对 D-08～D-11 与既有业务链做**定向复跑 + 覆盖核对**，只对真实缺口补测试。
- 结论：未发现新的业务缺陷；发现并修复 1 个**历史安全回归缺口**（TxnRepository 关键词注入
  无对抗性测试），其余能力均已有对应测试与金向量。

## 1. 源码未变化证明

```text
$ git diff --stat 1291d45..HEAD -- src/main pom.xml
(empty)
$ git diff --stat 1291d45..HEAD -- src/test
.../TxnRepositoryTest.java | 28 ++++++++++++++++++++
p5-modern/.../ReportGatewayTest.java | 17 +++++++++++++++++
```

应用主源码、pom、迁移脚本自 D4 可重现构建基线 `1291d45` 起未变；因此 V3.1 的
正式全量回归 1328/0/0/23 仍然有效，本轮只做定向验证（符合"只对实际改动重复昂贵回归"）。

## 2. 定向复跑（全部真实执行）

| 套件 | 结果 | 覆盖 |
|---|---|---|
| `TradeOpeningBalanceServiceTest` | 9/0/0/0 | 期初库存/应收/应付/资金/权益凭证、幂等、冲销、重开 |
| `TradeReceivableAgingServiceTest` | 3/0/0/0 | D-11=B 应收双口径（开票/到期） |
| `TradePayableAgingServiceTest` | 2/0/0/0 | D-11=B 应付逾期口径、无到期日分离 |
| `TradeGrossProfitServiceTest` | 4/0/0/0 | D-08/09/10（期间成本、净销售、平均库存）+ COST 撤权失败关闭 |
| `TradeVoucherTraceServiceTest` | 3/0/0/0 | 凭证 → 来源穿透、来源缺失标注 |
| `EmptyLedgerInvariantsTest` | 3/0/0/0 | 空账本不变量、重启持久化 |
| `TxnRepositoryTest`（含新增注入回归） | 29/0/0/0 | 分页/合计/排序白名单/绑定一致性 + SQL 元字符按字面量 |
| `ConsistencyFuzzTest` | 2/0/0/0 | 120 轮随机记账/转账/修改/作废不变量 |
| `p5-modern/billing-integration` 全模块 | **151/0/0/0** | 金向量（账龄 3、毛利 4）、D5 25 数据集、业务流、桥接、MDB 读取等 |

日志：`evidence/v341-business/`（surefire 文本 + Maven 日志）。

## 3. D-08～D-11 口径核对

- **D-08=A（成本按过账期间，5001 净额）**：`TradeGrossProfitService` 以期间内 5001 净额计算，
  金向量 `TradeProfitGoldenVectorTest` 4 例覆盖。
- **D-09=A（净销售 = 4001 净贷 − 4101 退货 − COGS）**：同上；跨期与退货场景由金向量锁定。
- **D-10=A（平均库存 =（期初+期末）/2，期初含期间首日 opening 凭证）**：
  `accountOpeningBalance` 含 `DOC_OPENING_*`/`OP_OPENING_*` 且限期间首日；金向量覆盖。
- **D-11=B（开票账龄 + 到期逾期双口径，缺到期日单列）**：应收/应付服务与金向量一致；
  应付逾期按 `payment_date` 判断。

## 4. 本轮新增测试（唯一真实缺口）

- `TxnRepositoryTest.sqlMetacharactersInKeywordAreBoundLiterally`：
  5 种注入载荷 + `%`/`_` LIKE 转义 + 数据未破坏断言；对应 Mimosa 历史 finding F-1
  （`G0V2-20_HISTORICAL_FINDINGS_REVIEW.md`）。
- 该测试在既有 T-Repo-09 参数化分组内，不新增运行期依赖或生产代码。

## 5. 未重复执行说明

- 未重跑 1328 项全量回归：主源码/pom 零变化（§1），符合任务书 §14；
- 未改动 Schema V17、成本历史、财务政策；未触碰真实账本；
- GUI 实机 20 项与便携探针维持 V3.0/V3.1 证据（本轮候选重建后双部署验收另行通过，
  见 `LICENSE_COMPLIANCE_AUDIT.md` §4）。
