# PHASE5-TRUST-AND-COMPATIBILITY-CLOSURE-01 — 最终报告

日期：2026-11-02
提交：`193ad97`
候选：`%TEMP%\Billing-2.1.0-Trust-Closure-Candidate-193ad97\Billing`
结论：**核心三项缺口已闭环到可交付程度；仍存在 P2 级未覆盖项。未达到无条件 A，建议按 A-（有条件候选）处理，正式发行批准仍由用户作出。**

## 0. 总览

| 缺口 | 结论 | 证据强度 |
| --- | --- | --- |
| T1 数据库读取失败 / 旧快照 | 核心路径 PASS；异步竞态 PARTIAL | 真实 GUI + 自动化测试 |
| T2 Phase 4 旧账本授权 | 受控修复 PASS；真实迁移缺陷/动态回滚 PARTIAL | 真实 CLI + 测试 + 同构 GUI 对照 |
| T3 TXN 授权 GUI | 授权/撤销 GUI PASS；grantee 全链路 GUI PARTIAL | 真实 GUI + 自动化测试 |

全量回归：**964 tests / 0 failures / 0 errors / 2 skipped**（主工作区与独立克隆均通过）。

## 1. 三个缺口是否真的关闭？

### T1 — 基本关闭，异步竞态未完全关闭

已做到：

- 失败进入 ERROR，清空指标卡、图表、最近账单、目标、列表行、合计；
- 不推进最后成功时间；
- 总览饼图标题中的旧金额也清空；
- 账单列表失败不再显示“还没有账单”，改为“暂时无法读取账单 / 重试”；
- 报表失败/取消后导出 CSV / Excel / 打印禁用；
- 真实 GUI：删除 `v_txn_detail` 视图触发真实读取失败 → ERROR → 旧金额不可见 → 恢复视图 → 重试成功。

未完全做到：

- “旧请求晚于新请求返回”的毫秒级异步竞态没有动态压测；报告页已有 ticket/generation/actor 四重校验，但该项只能算 PARTIAL。
- 外壳状态栏“数据库正常 / 待确认账单 N 笔”不随单页失败同步失效。

### T2 — 缺口已定性，受控修复可用；不能自动修复原始账本

已做到：

- 区分 A（seed-demo 生成器缺陷）、B（迁移缺陷，未复现）、C（历史导入孤儿，交给既有 import-repair）；
- 原始账本诊断 155 项缺失，全部 UNKNOWN_OWNER；
- 新增 CLI：只读诊断 / dry-run / 显式 owner+visibility+确认词修复；
- 快照、单事务、审计、幂等、修复后重新扫描；
- 实测补写 155 项，第二次 0 项；`check --full` 通过；已有 PRIVATE 授权未被覆盖。

未完全做到：

- 没有找到真实的 v1→v2 漏回填样本；
- 没有构造事务中途失败并验证回滚；
- 修复后未再次跑完整 GUI 截图，GUI 行为沿用同构兼容副本。

### T3 — GUI 能力已关闭，grantee 全链路未逐项点击

已做到：

- 家庭中心“隐私授权”列出当前成员自己的 PRIVATE 账单；
- 真实 GUI 完成 grant 与 revoke，均需再次验证 PIN；
- 撤销后 `requireView`、详情、列表、报表汇总立即拒绝/排除；
- 新增 UI 测试断言 TXN 资源出现。

未完全做到：

- 没有在 GUI 中切换到被授权成员后逐项点击列表、详情、报表、CSV、XLSX、打印；
- CSV/XLSX/打印共用同一 `ReportPackage` 授权查询，自动化测试覆盖了报表汇总，但未覆盖导出文件内容。

## 2. 是否引入新的 P0/P1？

**没有发现新的 P0/P1。**

新增残留均为 P2/P3：

- P2：T1 异步竞态未压测；T2 真实迁移缺陷未复现、动态回滚未测；T3 grantee GUI 全链路未逐项点击。
- P3：外壳状态栏不随单页失败失效；故障注入未覆盖磁盘 I/O/权限拒绝；Mimosa 扫描不等于安全认证。

## 3. 原始 Phase 4 与修复副本的行为

| 账本 | 2.1.0 行为 |
| --- | --- |
| 原始 `seed-demo` 账本 | 只显示「现金 635.00」；3 个账户与 145 笔历史不可见。**这是真实兼容缺陷的表现。** |
| 手工补写 access 的兼容副本 | 4 账户 / 145 账单 / 66 分类 / 4 预算 / 3 规则；余额不变；报表/CSV/XLSX 可用。 |
| 本轮 CLI 修复副本 | access 与兼容副本同构；`check --full` 通过；未再次截图。 |

原始账本没有 owner 证据（account/budget/recurring 无 owner 列，145 笔账单 `member_id` 全为 NULL），所以工具拒绝猜测；正确输出是 UNKNOWN_OWNER，而不是自动归管理员。

## 4. TXN 授权是否 GUI 验证？

**是，grant 与 revoke 都在真实 Windows GUI 完成。**

- grant：成员「验收成员」→ 家庭中心 → 隐私授权 → 选择“账单 · ¥33.00 · H6 私人” → 选择管理员 → 再次验证 PIN → DB 新增 active grant。
- revoke：滚动到“当前有效授权” → 选中 → 撤销 → 危险确认 → PIN → `revoked_at` 写入。
- 截图：`t3-01`…`t3-04`。

但“被授权管理员登录后逐项查看列表/详情/报表/CSV/XLSX/打印”没有 GUI 逐项点击；自动化测试覆盖了列表、详情、报表汇总的授权/撤销。该部分保持 PARTIAL。

## 5. 查询失败是否进入 ERROR 并恢复？

**是。**

- 总览：错误横幅出现，旧金额 `130,615.40` 不可见，“重新加载”可见；恢复视图后重试金额恢复。
- 账单列表：旧行消失，页脚“读取失败，已隐藏上次结果”，占位“暂时无法读取账单/重试”；重试恢复。
- 报表：显示“报表读取失败”，导出/打印 `IsEnabled=false`；重试恢复。

状态枚举 `IDLE/LOADING/SUCCESS/EMPTY/ERROR/CANCELLED/STALE_SNAPSHOT` 已落地；`lastSuccessAt` 在失败时不推进。

## 6. 全量测试与独立克隆

| 项目 | 结果 |
| --- | --- |
| 主工作区 `mvn -B clean verify` | 964 / 0 / 0 / 2，BUILD SUCCESS |
| 独立克隆 `193ad97` `mvn -B clean verify` | 964 / 0 / 0 / 2，BUILD SUCCESS |
| Surefire XML | 106 |
| ArchitectureTest | 10/10 PASS |

基线 960 tests；本轮新增 4 个测试（含 1 个新测试类）。

## 7. 候选是否与源码一致？

- 源码提交：`193ad97`。
- 候选 JAR：`65c6beae…10d3`，来自主工作区 `clean verify`。
- 独立克隆 JAR 归档哈希不同：`b387244d…804f`，原因是 Git 把 CSS/FXML/pom 按 CRLF 检出；解包后所有 `.class` 条目逐字节一致。
- 因此：**编译产物与提交源码一致；不声称归档字节可复现。**
- 候选 `check --full` 与启动 smoke 通过；`SHA256SUMS.txt` 186 条。

## 8. 是否达到 A 级发行批准？

**没有达到无条件 A。**

- 核心用户可见缺口已闭环，测试/克隆/候选均通过，可以达到 **A-（有条件候选）**。
- 不能给 A 的原因：T1 异步竞态未动态压测；T2 真实迁移缺陷未复现且动态回滚未测；T3 grantee GUI 全链路未逐项点击。
- 这些是 P2 级，不是 P0/P1，但“A 级”要求更完整的证据覆盖。

**正式发行批准没有作出，也不应由本轮自动作出。**

## 9. 仍需用户决定的事项

1. 是否接受原始 Phase 4 账本“无 owner 证据 → UNKNOWN_OWNER，不自动修复”的结论；若用户能确认 owner，可按指南显式修复。
2. 是否要求补做 T1 异步竞态毫秒级压测后再评级。
3. 是否要求补做 T3 grantee 的列表/详情/报表/CSV/XLSX/打印逐项 GUI 验收。
4. 是否要求补做 T2 事务中途失败回滚测试，以及真实 v1→v2 迁移样本。
5. 是否接受外壳状态栏在单页读取失败时仍显示旧“待确认账单 N 笔”。
6. 是否在正式发布前到无 JDK 的干净机器执行完整 33 步复验。

## 10. Phase 5 开发是否可以停止？

**在本任务范围内可以停止。**

- 没有新的 P0/P1；
- 三项核心缺口均有代码、测试、真实 GUI/CLI 证据；
- 候选已封板到 `193ad97`；
- 剩余项是 P2/P3 证据补强，不是阻断发布的已知越权或数据损坏。

但“停止开发”不等于“批准发行”。正式发行仍需用户对第 8、9 节作出决定。

## 附：交付物索引

- `PHASE5_TRUST_CLOSURE_BASELINE.md`
- `PHASE5_DATABASE_ERROR_CACHE_FIX.md`
- `PHASE5_PHASE4_ACCESS_COMPATIBILITY.md`
- `PHASE5_HISTORICAL_ACCESS_REPAIR_GUIDE.md`
- `PHASE5_TXN_AUTHORIZATION_UI_ACCEPTANCE.md`
- `PHASE5_TRUST_CLOSURE_PERMISSION_AUDIT.md`
- `PHASE5_TRUST_CLOSURE_GUI_ACCEPTANCE.md`
- `PHASE5_TRUST_CLOSURE_REGRESSION.md`
- `PHASE5_TRUST_CLOSURE_CANDIDATE.md`
- `PHASE5_TRUST_CLOSURE_KNOWN_LIMITATIONS.md`
- `PHASE5_TRUST_CLOSURE_EXECUTION_LOG.md`
- 本文件
- `docs/screenshots/phase5-trust-closure/`（T1 9 张、T3 4 张、候选启动 1 张）
