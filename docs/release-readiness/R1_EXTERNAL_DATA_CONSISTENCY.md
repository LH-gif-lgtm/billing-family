# R1 — 外部数据库变化后的列表一致性

日期：2026-11-03
结论：**PASS（2 秒内检测并刷新）；不宣称实时同步。**

## 1. 根因

账单列表只在 `onShow`/手动查询时刷新；窗口焦点与授权监听都不覆盖“外部连接提交”。`AuthorizedTxnRepository.analysisRevision()` 已提供 `total_changes + data_version`，但列表未使用。

## 2. 修复

- 列表页可见时每 **2 秒**读取一次 `analysisRevision`（只读 PRAGMA，不加载财务数据）。
- 版本变化才重新查询；版本不变不产生 UI 刷新。
- 页面隐藏（`onHide`）立即停止轮询。
- `ERROR` / `CANCELLED` / `STALE_SNAPSHOT` 状态不自动重试，避免错误弹窗循环。
- 同一机制接入总览与报表页；报表只有版本变化才 `startLoad()`。
- 详情窗口仍按焦点重新鉴权；打印按钮仍按新查询校验快照。

## 3. 真实 GUI 证据

500K 账本，MEMBER-B 已获 `TXN-A-PRIVATE-102` 授权：

| 外部动作 | 结果 |
| --- | --- |
| 外部修改金额/备注（67.89 → 68.90，`EXT-102-UPDATED`） | 2 秒内列表显示新备注/金额，旧备注消失 |
| 外部新增 FAMILY 账单 `EXT-ADD-900001` | 2 秒内出现新行 |
| 外部撤销 TXN 授权 | 2 秒内被授权账单消失，FAMILY 账单保留 |

脚本输出：

```
R1_POLL_BEFORE_OLD=True
R1_POLL_UPDATE_NEW=True
R1_POLL_UPDATE_OLD_ABSENT=True
R1_POLL_ADD_NEW=True
R1_POLL_REVOKE_OLD_ABSENT=True
R1_POLL_REVOKE_FAMILY_PRESENT=True
```

截图：

- `evidence/r1/r1-17-poll-update.png`
- `evidence/r1/r1-18-poll-revoke.png`

## 4. 边界

- 不是实时推送；最坏约 2 秒窗口。
- 外部物理删除账单被数据库触发器禁止，未测试。
- 外部替换数据库文件/恢复期间查询未测试；恢复走应用内 `RestoreService`，会关闭并重建连接。
- 页面隐藏时不轮询；重新显示 `onShow` 会重新查询。
- 查询失败进入 ERROR 后不自动重试；用户点“重试”。

## 5. 判定

R1 **PASS**：外部新增/修改/撤销授权在 2 秒内反映到列表；旧行不再持续展示。
