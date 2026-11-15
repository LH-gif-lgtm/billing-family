# G0V2-14 Java SQL 污点深度覆盖报告（V3.4.1）

- 日期：2026-11-15
- 依据：`GATE0_SECURITY_ACCEPTANCE_STANDARD_V2.md` §3 G0V2-14、§4 条件 3
- 范围：Java 源码中进入 JDBC 查询文本入口（`prepareStatement/prepareCall/execute*/addBatch`）的数据流
- 结论级别：**两层独立检测已落地并有全库证据；残余风险书面接受仍待用户（Q4）**
- 证据目录：`evidence/g0v2-14/`（本轮全部日志，SHA-256 见提交后封印链）

## 1. 两层架构（方法论独立）

| 层 | 实现 | 判定方法 | 权威性 |
|---|---|---|---|
| 深度层 | `tools/security/R7SqlCheck.java`（JDK 21 编译器 API，全源一次归因） | "汇点实参必须可证明为常量/安全派生"：字面量、编译期常量、私有方法返回值（全调用点实参）、final 字段、数值 sanitizer、常量 format/join、局部 builder 完整变更史、常量 `split`/`List.of` 派生元素 | **authoritative**：任一未证明即 REVIEW，无抑制参数 |
| 第二意见层 | `tools/security/semgrep/java-security.yml` 中 `mode: taint` 规则（Semgrep OSS 1.136.0） | 从**外部入口**（public/protected 方法 String 形参）过程内追踪到 JDBC 汇点；数值/布尔/UUID 规范化切断污点 | 独立引擎、独立方法论；与深度层互证 |

门禁层（`BillingSecurityGate.mjs`）对两层的裁决做**同线互证**：仅当 Semgrep 的 SQL 规则命中行上**所有** JDBC sink 均被 R7 证明为常量（且该行 syntactically 只含这些调用）时，该命中降级为 `semgrepAdvisory` 记录；否则一律阻断。Semgrep 对非 `java.sql` 接收者（如自研执行器）的命中不存在 R7 sink 可证明，保持阻断。

## 2. 用例矩阵（实测，`coverage.log`）

用例集 `tools/security/fixtures/g0v2-14/`：6 个文件、40 个 sink，期望裁决 21 阻断 / 19 放行，实测一致。

| 用例集 | 内容 | R7 阻断 | Semgrep 命中规则 | 结论 |
|---|---|---|---|---|
| PositiveCases（14） | 直接拼接/局部变量/私有方法返回/非 final 字段/String.format/StringBuilder/String.join/三元/复合赋值/多跳/execute/createStatement 链/split 动态/List.of 动态 | 14/14 | direct+widened+taint | 全拦 |
| NegativeCases（18） | 字面量/字面量拼接/static final/私有方法字面量返回/`?` 绑定/文本块/final 字段/switch 字面量/format 全常量/StringBuilder 全常量/parseInt/Long.valueOf/UUID/BigDecimal/串常量子串 split/List.of 全常量 | 0 | 仅 fast-layer 4 处（见 §4） | 深度层全放行 |
| AdversarialCases（5） | builder 别名、逃逸到方法、逃逸到字段、工厂返回引用、append 链混入动态段 | 5/5 | 0（方法为包内，taint 不取源） | 对抗不可绕，R7 独立覆盖 |
| SanitizerCases（2） | S1 `Integer.parseInt` 拼 LIMIT；S2 未规范化 LIMIT | 1（仅 S2） | S2 三条规则命中，S1 仅 fast-layer 语法命中 | sanitizer 语义正确 |
| CrossFileA/B（1） | A 调 B 返回拼接 SQL | 1/1 | taint 保守命中 | 跨文件覆盖 |

关键回归：修复过程中曾引入 1 个真实缺陷（builder 追加操作数被误当作"builder 原值"证明），被 N10 用例发现并修正为独立 `mutations` 通道；别名/逃逸五例用于锁定该修复。

## 3. 全库实测

| 范围 | 文件 | JDBC sink | R7 REVIEW | Semgrep 结果 |
|---|---|---|---|---|
| `src/main/java` | 423 | 714 | **1**（`Migrator.java:248`，pending 例外） | 0 |
| `src/test/java` | 202 | 197 | **0** | 1（已同线互证降级为 advisory：`InventoryTransitCostTest.java:254`，R7 该行 sink=PROVEN） |
| 合计 | 625 | 911 | 1 | 1 advisory，0 blocking |

工具与失败关闭：javac 归因失败即退出；Semgrep 工具缺失/JSON 损坏/覆盖不齐即拒绝提交；625 文件扫描 0 工具失败（`tooling.txt`、`semgrep-full.txt`）。

## 4. 误报矩阵（FP）与处置

| 站点 | 层 | 原因 | 处置 |
|---|---|---|---|
| `InventoryTransitCostTest:254`（真实） | fast-layer direct/widened | `"SELECT * FROM " + table`，`table` 来自 `List.of(常量…)` 的 foreach | R7 派生证明 → 门禁同线互证降级 advisory；Sink 证据 `SINK …:254 PROVEN` |
| N9 `String.format("…%s", "demo")` | fast-layer widened | 语法层不能看实参常量性 | R7 证明 → advisory（测试矩阵记录，不放宽规则） |
| N11 `"… LIMIT " + Integer.parseInt(x)` | fast-layer widened | 语法层不能识别数值 sanitizer | R7 数值 sanitizer 证明 → advisory |
| N14 `"… LIMIT " + Long.valueOf(x)` | fast-layer widened | 同上 | 同上 |
| N18 `List.of` 常量循环拼接 | fast-layer direct | 语法层看不到循环源 | R7 派生证明 → advisory |
| 6 处私有 SQL 助手（`AuthorizedFamilyFinanceRepository:358`、`FamilySecurityRepository:48`、`TradeMasterDataRepository:738`、`MigratorTest:148`、`InventoryAccessFoundationTest:251`、`InventoryClosureV16MigrationTest:90`） | taint（初版） | 初版把任意 String 形参当源，未利用调用点实参证明 | 源收敛为 public/protected 外部入口（私有助手由 R7 全源验证调用点）；全库复扫后消失 |

未发现需要放宽既有 Semgrep 规则的场景；未新增任何抑制参数。

## 5. 漏报矩阵（FN）与残余

| 残余 | 事实核查 | 补偿控制 | 状态 |
|---|---|---|---|
| 反射/动态加载构造 SQL | `src/main/java` 全库 grep：`Class.forName/getDeclaredMethod/…invoke/MethodHandles/ScriptEngine/URLClassLoader` 均无命中；反射只存在于测试工具（`UiSnapshotTool`、`Phase4EIntelligenceUiTest`），不触碰 JDBC | 深度层对公共入口保守阻断；测试辅助不在运行期路径 | 残余（Q4 书面接受） |
| 非 JDBC 命名的自研执行器（如 `dao.query(String)`） | 主源码无此类执行器；所有 714 个 sink 均为 `java.sql.Connection/Statement` 子类型 | fast-layer 对 `execute*/prepare*/addBatch` 方法名跨接收者命中；新执行器一旦使用这些命名即被语法层拦截 | 残余（Q4） |
| 跨过程污点（公共方法参数 → 另一公共方法 → sink） | R7 对非 private 方法形参**一律不可证明** → 直接 REVIEW；Semgrep OSS 无跨过程传播 | R7 已覆盖该形态（保守方向） | 无漏报（保守误报已由 §4 治理） |
| 包内（无修饰符）方法形参作为 taint 源 | taint 层源仅 public/protected | R7 对非 private 形参不可证明 → REVIEW | 无漏报 |
| 标识符/列名拼接（不可参数绑定） | 如 `"WHERE " + column + " = ?"`，全部调站点为字面量 | R7 全调用点实参证明；未来动态调用点立即 REVIEW | 受控 |
| 迁移脚本执行器 | `Migrator.java:248`，脚本为 classpath 版本化资源，SHA-256 编译期常量校验 + 关键字白名单 + 事务/FK 校验 + 清单测试 | R7 例外登记 `R7-EXC-001`（哈希绑定、有效期、审批门控） | **PENDING_USER_DECISION**，门禁保持阻断 |

## 6. 例外机制（本轮新增，可审计）

`tools/security/r7-exceptions.json` + 门禁校验规则：

1. 只允许降级 **R7 REVIEW**；Semgrep 发现永不可例外（控制组用例证明）。
2. 条目绑定 `文件 + 行号 + 该行 trim 后 SHA-256`；代码行任何变化 → `R7_EXCEPTION_HASH_MISMATCH` 阻断。
3. `approval` 非 `APPROVED`（当前 `PENDING_USER_DECISION`）→ `R7_EXCEPTION_PENDING_APPROVAL` 阻断；无自行批准路径。
4. `expiresAt` 过期 → `R7_EXCEPTION_EXPIRED` 阻断。
5. 条目对应文件被 staged 却不再产生该行 REVIEW（代码已修复）→ `stale R7 exception` 阻断，禁止僵尸抑制。
6. 条目 schema/哈希/审批人字段不合法 → 门禁 fail-closed。

唯一现存条目：`R7-EXC-001`（Migrator 迁移语句批次），哈希实测匹配，审批状态 **PENDING_USER_DECISION**（待 Q4 合并决定：书面接受或要求生成式常量重构）。在其获批前，任何包含 `Migrator.java` 变更的提交都会被阻断——这是刻意的。

## 7. 门禁控制组

`Test-BillingSecurityGate.mjs`：22/22 通过（原 15 例 + 7 例新增）：

- 原规则：参数绑定/固定 SQL/非 SQL 拼接接受；直接/跨文件拼接、MD5、命令拼接拒绝；非 Java 7 例；符号链接；工具缺失 fail-closed。
- 新增：批准例外接受（receipt `r7Exceptions=1`）；哈希漂移拒绝；pending 拒绝；Semgrep 不可例外；stale 例外拒绝；同线互证接受（`semgrepAdvisory=1`）；自研执行器拼接拒绝。

`Test-SemgrepRules.ps1`：UNSAFE 命中 3 条必选规则、SAFE 0 命中，PASS（同时修复了 PowerShell 文本重定向破坏 UTF-8 JSON 导致解析失败的测试基础设施缺陷）。

## 8. 结论

- G0V2-14 的**技术面已完成**：明确范围（JDBC 查询文本，911 sink）、两层独立检测、正/反/边界/跨文件/返回值/字段/sanitizer/对抗用例、FP/FN 矩阵、全库证据、门禁互证与例外治理。
- 相较 V3.3 的 PARTIAL：消除了"无第二意见"缺口；不再有未解释的"全库 0 FP"表述（真实存在 1 处 pending 例外与 1 处 advisory）。
- 剩余为**用户风险接受**：§5 的反射/自研执行器残余，以及 `R7-EXC-001` 是否批准。二者并入 Q4，不由工程自动批准。
- 正式状态：`G0V2-14 = VERIFIED（明确范围内，残余接受待 Q4）`；B1 仍 `PENDING_USER_DECISION`，FORMAL_ACCESS 仍 `DISABLED`。
