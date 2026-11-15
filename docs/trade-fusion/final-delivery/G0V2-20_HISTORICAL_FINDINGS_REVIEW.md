# G0V2-20 历史 Mimosa Open Findings 复核报告（V3.4.1）

- 日期：2026-11-15
- 对象：`.mimosa/finding-ledger/v1` 中状态为 `open` 的 3 条历史 finding（原始编号保留）
- 原则：**不因新门禁通过而自动关闭旧问题**；不手工改写厂商 ledger；能验证的立即验证。
- 结论：3 条 finding 的**工程处置已逐项落定**（1 条已修复并有回归测试、2 条为测试非安全用途的
  工具误报），但厂商 ledger 状态仍为 `open`，G0V2-20 维持 **BLOCKED（历史保留）**。

## 1. Ledger 现状（只读采集）

| 项 | 值 | 证据 |
|---|---|---|
| ledger 位置 | `.mimosa/finding-ledger/v1` | `ledger list` |
| 状态 | complete；batches=300、events=344、findings=131 | `ledger-open-findings.txt` |
| coverage 历史 | complete=243 / partial=57 / inconclusive=57 | `ledger show` snapshot |
| open 数量 | **3** | 下方逐项 |

> batches 从 2026-11-13 的 279 增至 300：为厂商 Hook 在本会话工具调用/停止时自动追加，
> 未执行任何手工 `ledger record`，未修改既有批次内容。

## 2. 逐项复核

### F-1 `mimosa-59f5df70b71ace95b44f0d80` — TxnRepository.java（SQL 注入候选）

| 字段 | 原始记录 |
|---|---|
| 首次/最后事件 | 2026-11-02T01:59:12.837Z |
| codeEvidenceHash | `03ba1f34…ec4e6f` |
| lastRevision | `b50dc9db538899fa6aa83bd56a3825d8aa4bb480` |
| scope / status | direct / open |
| 原始判定 | 搜索查询的 SQL 文本构造可疑（未区分动态拼接与固定语句） |

**当前代码**（`src/main/java/com/billing/repository/TxnRepository.java:270-287`）：

- `openSearchStatement` 为 6 条**完全固定**的 `prepareStatement` 字面量（TIME/AMOUNT/CREATED_AT × 升降序），
  筛选值全部 `?` 绑定；`bindFilters` 固定 15 个占位符；
- 关键词经 `JdbcSupport.likePattern` 转义 `\ % _` 后**作为参数绑定**（`LIKE ? ESCAPE '\'`）；
- 当前 line 280 已是固定语句分支，不存在拼接。

**本轮验证（新增回归）**：

- 新增 `TxnRepositoryTest.sqlMetacharactersInKeywordAreBoundLiterally`（T-Repo-09）：
  注入载荷 `' OR 1=1 --`、`x' OR '1'='1`、`'; DROP TABLE txn; --`、`" OR ""="`、`' UNION SELECT 1 --`
  一律零匹配、总数 0、不抛异常；`%`/`_` 仅按字面量匹配；数据行数不变；
- `mvn -o -Dtest=TxnRepositoryTest`：**29 tests / 0 failures / 0 errors / 0 skipped**（`txnrepository-test.txt`）；
- R7 全源：该文件 40 个 JDBC sink 全部 `PROVEN`（`r7-sinks-txnrepository.txt`）；
- Semgrep：该文件 0 命中（全库扫描证据 `evidence/g0v2-14/semgrep-full.txt`）。

**处置**：`ENGINEERING_VERIFIED_FIXED`（代码与回归证据足以支撑"当前实现无该注入路径"）。
**Ledger 状态**：仍 `open`（厂商 `validate` 拒绝，见 §3），不自行改账。

### F-2 `mimosa-14511f330aa1381880ef0b7a` — ConsistencyFuzzTest.java（弱随机候选）

| 字段 | 原始记录 |
|---|---|
| 首次/最后事件 | 2026-09-23T18:39:11.522Z |
| codeEvidenceHash | `f7ff78e9…4de407` |
| lastRevision | null |
| 原始判定 | 测试中使用 `java.util.Random`（弱随机） |

**当前代码**（`src/test/java/com/billing/service/ConsistencyFuzzTest.java`）：

- `Random random = new Random(SEED)`（`SEED=20260924L`）仅用于生成**可复现的模糊操作序列**；
- 类注释明确说明固定种子是刻意设计（失败可复现），且"本测试不涉及任何安全用途（不生成密钥、不作安全决策）"；
- 全文件检索无 `SecureRandom`/`UUID`/token/password/secret 使用；随机值不参与身份、密钥、授权决策；
- 原始 finding 对应 2026-09-23 的旧修订；当前文件（`git blame`）自 2026-10-11 `6802149` 起已重写，
  原 line 55 现为空行、line 89 为断言语句，codeEvidenceHash 已不匹配。

**本轮验证**：`mvn -o -Dtest=ConsistencyFuzzTest`：**2 tests / 0 failures / 0 errors / 0 skipped**（`fuzz-test.txt`）。

**处置**：`ACCEPTED_NON_SECURITY`（测试可复现性所需的伪随机，非安全用途）。Ledger 仍 `open`。

### F-3 `mimosa-43ec6bd961c07a58e02e0df8` — ConsistencyFuzzTest.java（弱随机候选）

| 字段 | 原始记录 |
|---|---|
| 首次/最后事件 | 2026-09-23T18:39:11.522Z |
| codeEvidenceHash | `964219d5…bb9a34` |
| lastRevision | null |

与 F-2 同一文件、同一设计（第二个 `Random(SEED+1)` 场景，仍为固定种子可复现模糊测试），
验证与处置同 F-2：`ACCEPTED_NON_SECURITY`，ledger 仍 `open`。

## 3. 为何不能关闭 ledger（外部规则）

```text
$ node <mimosa-cli> validate mimosa-59f5df70b71ace95b44f0d80 --project <repo>
✗ finding 的静态闭环证据不是 ledger 最新完整批次，拒绝被无关批次遮蔽后升级
```

- 厂商规则：finding 的静态闭环证据必须来自 ledger **最新完整批次**；当前最新批次为后续无关批次，
  因此拒绝升级该历史 finding。该规则是防止"被无关批次遮蔽后误升级"的安全设计，不是本仓库可配置项。
- 未执行 `ledger record` / `ledger prune` / 手工改 JSON；`prune` 仅 dry-run 且厂商注明无 `unlinkat` 语义。
- 因此三条 finding 的**工程事实**已核实，但**ledger 状态不可由本仓库安全地改写**。

## 4. G0-1 关系与结论

- G0-1（Mimosa sealed scan 的 Java 跨文件投影缺失）仍 **BLOCKED**；本报告不改变该结论，
  也不把 3 条 open findings 写成"已验证修复"。
- 新安全体系（BillingSecurityGate + R7 + Semgrep 双层 + 证据封印）已作为**并行门禁**运行，
  G0V2-20 的关闭仍需：供应商修复后可验证的 ledger 升级路径，或用户作出"新体系取代 Mimosa"的正式决策。
- 状态：`G0V2-20 = BLOCKED（历史保留）`；工程处置记录见上，用户决策项并入最终问答清单。
