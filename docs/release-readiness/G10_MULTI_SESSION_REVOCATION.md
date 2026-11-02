# G10 — 多会话 TXN 授权撤销边界

日期：2026-11-02
结论：**产品为单实例、单活动会话；不支持跨进程实时撤销。已声明的边界内 PASS，跨进程即时撤销不再作为承诺。**

## 1. 实际运行模型

代码：`SingleInstanceLock` + `Launcher` 在数据目录 `.billing.lock` 上取独占文件锁；拿不到锁时进入 `alreadyRunning` 界面并退出。

真实测试：

- 启动最终候选第一个实例，登录窗口“家庭成员登录”；
- 再启动第二个 `Billing.exe`；
- 第二个窗口标题：**“Billing 已在运行”**；
- 第二个实例不打开数据库、不登录。

截图：`evidence/g10/g10-01-second-instance.png`。

因此：

| 场景 | 是否支持 | 结论 |
| --- | --- | --- |
| 两个进程同时打开同一账本 | 否 | 单实例锁拒绝 |
| 同一进程两个活动身份 | 否 | 单一 `SecuritySession` |
| 同一进程内 grant/revoke 后页面失效 | 是 | permission generation + 页面监听 |
| 跨进程实时撤销 | 否 | 无 IPC；不得宣称支持 |
| 跨设备同步 | 否 | 产品定位为独立本地账本 |

## 2. 外部数据库修改的补偿

虽然不支持双实例，但外部工具/恢复仍可能修改数据库。为避免旧缓存继续泄露：

1. **详情窗口**：重新获得焦点时重新 `familyFinance.transaction(actor, txnId)`；失败立即关闭。
2. **打印预览**：点击“打印…”时用新的 `ReportCenterViewModel` 重新读取当前报表，比较 `totals` 与预览快照；不一致拒绝打印。
3. **列表/报表**：刷新/重新进入页面会重新查询；不存在跨进程推送。

## 3. 真实外部撤销测试

前置：MEMBER-B 对 `TXN-A-PRIVATE-102` 有活动 grant。

步骤与结果：

1. B 登录，搜索 `TXN-A-PRIVATE-102`，打开详情；
2. 外部 SQL 撤销 grant（模拟外部数据库修改）；
3. 切到记事本再切回详情；
4. `DETAIL_CLOSED_AFTER_FOCUS=True`：详情自动关闭；
5. 点击“查询”：`AFTER_EXTERNAL_REVOKE_EMPTY=True`，`ROW_AFTER_EXTERNAL_REVOKE=False`；
6. 重新授权后打开报表打印预览，外部撤销，点击“打印…”；
7. `STALE_PRINT_BLOCKED=True`：弹出权限/数据已变化错误，未进入系统打印。

截图：

- `g10-02-detail-before-external-revoke.png`
- `g10-03-after-external-revoke-refresh.png`
- `g10-04-stale-print-blocked.png`

## 4. 已声明边界

- 同一桌面进程内：grant/revoke 后列表、总览、报表、详情、打印预览通过权限监听/版本检查失效。
- 外部数据库修改：详情在焦点回归时重新鉴权；打印在点击时重新查询；列表/报表需刷新/重进。
- 跨进程：不支持，第二实例被拒绝。
- 跨设备：不支持，不引入同步。

## 5. 未覆盖

- 真正的两个活动会话同时查看同一 TXN 的并发场景：产品不支持，无法测试。
- 外部修改后列表在**不刷新**时仍保留旧行；这是单实例/无推送的已知边界，需用户刷新或重新进入页面。
- 外部修改发生在打印校验之后、页面实际送印之前的毫秒级竞态无法完全消除。

## 6. G10 判定

**PASS（单实例/单会话边界）**。所有产品声明支持的场景已验证；不支持的跨进程实时撤销已明确记录，不再作为 PARTIAL 缺陷。
