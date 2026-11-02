# R2 — 异步查询竞态与旧数据污染验收

日期：2026-11-02
结论：**连续刷新、快速页签切换、身份切换、授权/撤销交替、查询失败恢复均 PASS；取消/重试与未列出的底层故障为 PARTIAL/NOT TESTED。**

## 1. 统一状态语义

`QueryState`：`IDLE / LOADING / SUCCESS / EMPTY / ERROR / CANCELLED / STALE_SNAPSHOT`。

- ERROR / CANCELLED / STALE_SNAPSHOT 禁止把旧快照当作当前结果；
- `lastSuccessAt` 只在成功时推进；
- 总览、账单列表失败时清空金额/行/图表；
- 报表失败/取消清空 `summaryResult` 并禁用导出/打印；
- 页签缓存比较 `analysisRevision`，版本变化后不再复用旧页签；
- 导出写文件前后校验 actor/generation/revision，失败删除文件；
- 打印预览打印按钮再次校验权限/数据版本。

## 2. 真实 GUI 压力

环境：`%TEMP%\Billing-R1-GUI`，Windows 11，1440×900，合成三身份账本。

| 场景 | 次数 | 结果 |
| --- | --- | --- |
| 连续点击账单“查询”刷新 | 100 | 0 异常；avg 99.02 ms，P95 111.99 ms；最终列表正确 |
| 报表页签快速切换（7 个页签循环） | 100 | 无错误对话框；最终分类页正常显示 |
| 查询失败 → 关闭错误 → 恢复视图 → 重试 | 30 | 30/30 进入错误、30/30 恢复；avg 4148.53 ms，P95 4194.03 ms（含对话框等待） |

截图：

- `docs/release-readiness/evidence/r1/r2-01-list-100-refresh.png`
- `docs/release-readiness/evidence/r1/r2-02-report-100-tab-switches.png`
- `docs/release-readiness/evidence/r1/r2-03-failure-recovery-30.png`

## 3. Service/ViewModel 压力

`TxnAuthorizationChainTest.repeatedQueriesKeepAuthorizationAndStateStable`：

```
listRefresh=100 reportTabs=100 identitySwitch=50 grantRevoke=50 errorRetry=30
avgMs=1.66 p95Ms=2.07 maxMs=6.44 peakHeapMb=21
```

- 100 次 `TxnListViewModel.reload()`：每次 SUCCESS，行非空；
- 100 次报表 summary/category 装载：缓存 ≤32；
- 50 次 ADMIN→A→B 身份切换：每次 A 可见 101、B/Admin 不可见；
- 50 次 grant→B 可见→revoke→B 不可见；
- 30 次 ERROR 清空→重试 SUCCESS。

## 4. 旧请求/旧身份污染检查

- 报表控制器：`requestTicket`、`sectionTicket`、`SecuritySession.generation()`、actor 身份四重校验；旧回调直接丢弃。
- 报表页签缓存：`analysisRevision` 变化后 `startLoad()`，不 `applyCachedTab`。
- `TxnDetailDialog`：session clear / 本进程权限变化时关闭。
- `TxnListController` / `DashboardController`：权限变化时失效并重载；`onHide` 释放监听器。
- 打印预览：session clear / 权限变化关闭；打印前 `stillAuthorized` 校验。
- 导出：写文件前、回调交付前双重校验；失败删除已写文件。

## 5. 故障矩阵覆盖

| 故障 | 覆盖 | 结果 |
| --- | --- | --- |
| SQL 对象缺失（删除 `v_txn_detail`） | 真实 GUI 30 次 | PASS |
| 查询异常返回 | 真实 GUI 30 次 | PASS |
| 数据库恢复后旧任务返回 | 未构造 | NOT TESTED |
| 数据库文件损坏 | 未注入 | NOT TESTED |
| SQLite busy / 只读 / 连接关闭 / 超时 | 未注入（旧任务已有失败态测试） | PARTIAL |
| 取消查询 | 代码路径存在；GUI 查询过快无法稳定点中取消 | NOT TESTED |
| 20 次取消与重试 | 未执行 | NOT TESTED |

## 6. 结论

高频刷新、页签切换、身份切换、授权撤销和 30 次失败恢复没有出现旧数据回填、异常风暴或 UI 卡死。取消/重试和底层 I/O 故障仍未形成完整证据，因此 R2 为 **PASS（核心矩阵）/ PARTIAL（取消与底层故障）**。
