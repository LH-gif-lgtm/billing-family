# PHASE5 FAILURE VISUAL ACCEPTANCE

> 日期：2026-11-02（RB 发行阻断清零轮）
> 窗口：真实 `Billing.exe` / 真实 JavaFX 窗口
> 结论：**关键异常路径 PASS；数据库查询失败/只读等仍 NOT TESTED。**

## 1. 已实测

| 场景 | 截图/证据 | 结果 |
| --- | --- | --- |
| 无权限页面（访客数据安全） | `f3-guest-security.png` | 「仅家庭管理员可查看备份与恢复信息」；备份空状态；无私人数据 |
| 访客写操作被拒绝 | `rb5-guest-write-denied.png` | 「你没有权限查看或修改这项家庭财务数据。数据没有被修改。」；DB 仍 7 笔 |
| 会话过期（>5 分钟） | `rb3-session-expired.png` | 保存前弹出「再次验证身份」PIN 对话框 |
| 错误 PIN | `rb3-reverify-wrong.png` | 「成员或凭据不正确。数据没有被修改。」；无堆栈 |
| 取消二次验证 | `rb3-reverify-cancel.png` | 对话框关闭，未写入；账单数不变 |
| 正确 PIN | `rb3-reverify-correct.png` + DB | 验证通过后保存；重复提示「仍然添加」，确认后只写 1 笔 |
| 导出目标不可写 | `rb3-export-failed.png` | 「无法创建导出目录…数据没有被修改。建议检查该位置是否可写」；无半成品文件 |
| 备份目标不可写 | `rb3-backup-failed.png` | 「无法创建备份目录…数据没有被修改」；无假成功 |
| 无效备份文件 | `rb3-badbackup-result.png` | 拒绝纳入管理；`SQLITE_NOTADB` 被包装成用户提示；DB 未变，bad 文件未登记 |
| 恢复成功 | `rb3-restore-done.png` | 「恢复完成：7 笔账单、schema v2；操作前数据库保留为 …replaced_…」；不再出现「数据库连接已关闭」假失败 |
| 恢复后重启 | `f3-session-admin-dashboard.png` + DB | 账单 7、现金 901；PRE_RESTORE 8 笔；RESTORE 审计 SUCCESS |
| 打印预览身份失效 | `rb5-preview-after-logout2.png` + 窗口枚举 | 退出当前身份后预览关闭，仅剩登录窗口 |

## 2. 恢复保护核对

- 恢复前 PRE_RESTORE：`backup_2026-11-02_114820_PRE_RESTORE.db`，8 笔；
- 被替换库：`billing.db.replaced_20261102114820`，8 笔；
- 恢复后库：7 笔，现金 901；
- 审计：`RESTORE / DB / SUCCESS / identity:1`；
- 恢复成功提示出现「立即退出」；点击后进程退出，重新启动数据保持。

## 3. 本轮修复的异常处理缺陷

**恢复后假失败**：`DataSafetyViewModel.restore()` 在恢复已关闭数据库后又调用 `reload()`，用户看到「数据库连接已关闭 / 数据没有被修改」，实际恢复已成功。已移除该 reload，并新增 `BackupSettingAuditTest.restoreReturnsWithoutReloadingClosedDatabase`。

## 4. 本轮新增/未测

| 场景 | 状态 | 说明 |
| --- | --- | --- |
| 数据库只读 | **PASS** | `v3-db-readonly-login.png`：登录写入被拒「更新登录状态失败」；DB SHA 不变；窗口仍可响应 |
| 导出文件冲突 | **PASS** | 180 个预置同名文件；导出改名为 `_2`；180 个预置文件 SHA 全部不变；无覆盖/假成功 |
| 数据库查询失败 | **FAIL（未闭环）** | 破坏 DB 头后刷新/切页仍从连接缓存显示旧数据，未出现清晰错误/重试；不能标记 PASS |
| 损坏备份直接恢复 | NOT TESTED | 已测「纳入管理」校验拒绝；未绕过列表直接恢复 |
| 任务失败后重试 | PARTIAL | 报表取消/重试已有测试；失败任务 UI 重试未单独截图 |
| 深色/150% 失败态 | NOT TESTED | 本轮未做失败态主题/缩放矩阵 |

## 5. 结论

**F3 关键异常路径整体 PARTIAL。** 无权限、访客写拒绝、会话过期、导出/备份不可写、无效备份、只读数据库、导出冲突、恢复成功/重启均通过；**数据库查询失败注入未得到清晰错误与重试，反而显示缓存旧数据**，是未闭环项；损坏备份直接恢复仍未测。
