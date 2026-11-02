# G11 — 异步查询与底层 I/O 故障闭环

日期：2026-11-02
结论：**连续刷新/页签切换/失败恢复 PASS；取消与多数底层 I/O 故障仍 NOT TESTED/PARTIAL，不能写成全闭环。**

## 1. 已完成

| 场景 | 次数 | 结果 |
| --- | --- | --- |
| GUI 账单刷新 | 100 | 0 异常；avg 99.02 ms / P95 111.99 ms |
| GUI 报表页签切换 | 100 | 无错误对话框；最终页面正常 |
| GUI 查询失败→恢复 | 30 | 30/30 ERROR、30/30 恢复；avg 4148.53 ms / P95 4194.03 ms |
| Service 列表刷新 | 100 | SUCCESS，行非空 |
| Service 报表页签 | 100 | 缓存 ≤32 |
| 身份切换 | 50 | 每次授权边界正确 |
| grant/revoke 交替 | 50 | 授权后可见、撤销后不可见 |
| ERROR→重试 | 30 | 每次 SUCCESS |
| 数据库连接关闭 | 1 | `QueryConnectionFailureTest` PASS：ERROR、行清空、totalCount=0 |

Service 压力输出：

```
listRefresh=100 reportTabs=100 identitySwitch=50 grantRevoke=50 errorRetry=30
avgMs=1.66 p95Ms=2.07 maxMs=6.44 peakHeapMb=21
```

## 2. 取消/重试

尝试在 500K 合成账本上执行 20 次“刷新后立即取消”：

- 500,005 笔账单，231 MB；
- 报表查询在取消按钮可交互前已完成；
- 20/20 未找到可点击的“取消”按钮；
- 没有把“未取消成功”写成 PASS。

因此：

- `取消查询`：**NOT TESTED**（当前查询速度下无法稳定命中按钮）。
- `取消后立即重试`、`连续取消`、`页面关闭时取消`、`身份切换时取消`、`权限变化时取消`、`程序退出时取消`：**NOT TESTED**。
- 代码层 `cancelActiveTask` / `isCurrent` / 清空数据与禁用导出仍在；没有动态证据。

## 3. 底层故障矩阵

| 故障 | 状态 | 说明 |
| --- | --- | --- |
| 查询对象缺失（删 `v_txn_detail`） | PASS | 30 次 GUI 失败/恢复 |
| 数据库连接关闭 | PASS（ViewModel） | `QueryConnectionFailureTest` |
| SQLite busy | NOT TESTED | WAL 下外部写锁不阻塞读；未构造有效注入 |
| 数据库只读 | NOT TESTED | 读仍成功，无法触发读失败 |
| 数据库文件损坏 | NOT TESTED | 未在运行中稳定触发页读取失败 |
| 数据库文件被占用 | NOT TESTED | 现有连接持有句柄 |
| 恢复期间查询 / 查询期间恢复 | NOT TESTED | 未构造并发恢复 |
| 查询超时 | NOT TESTED | 无查询超时注入 |
| 文件权限拒绝 | NOT TESTED | 现有句柄绕过 ACL |

上述项目未执行，不得写成 PASS。

## 4. 状态语义

- `QueryState`：IDLE/LOADING/SUCCESS/EMPTY/ERROR/CANCELLED/STALE_SNAPSHOT。
- ERROR/CANCELLED/STALE 清空旧数据；失败不推进 `lastSuccessAt`。
- 报表页签缓存按 `analysisRevision` 失效。
- 详情/打印预览有权限/数据版本复核。
- 没有发现 UI 冻结、异常弹窗风暴、跨身份串用。

## 5. G11 判定

**PASS（核心刷新/切换/失败恢复）/ PARTIAL（取消与底层 I/O）**。取消与底层故障仍是发行覆盖缺口，需在 G17 风险登记中保留。
