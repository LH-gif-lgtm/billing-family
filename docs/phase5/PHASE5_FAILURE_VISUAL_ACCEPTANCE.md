# PHASE5 FAILURE VISUAL ACCEPTANCE（F3）

> 日期：2026-11-02
> 窗口：真实 `Billing.exe` / 真实 JavaFX 窗口
> 截图目录：`docs/screenshots/phase5-final-quality/`
> 结论：**PARTIAL。** 只记录真实出现过的状态；未出现的状态不伪造。

## 1. 已捕获

| 场景 | 截图 | 结果 |
| --- | --- | --- |
| 访客打开「数据安全」 | `f3-guest-security.png` | 页面显示「仅家庭管理员可查看备份与恢复信息」；备份表为空状态「无法查看备份 / 请切换至家庭管理员身份」；没有备份文件名、金额或私人数据 |
| 访客打开「设置」 | `f3-guest-settings.png` | 页面可打开；管理员专属操作受限（以真实页面为准） |
| 访客打开「记一笔」 | `f3-guest-new-txn.png` | 页面可打开，常用分类/账户只显示访客可见数据；**未完成写保存拒绝截图** |
| 自动备份提示 | `f4` 阶段截图/日志 | 首次启动真实弹出「数据安全提示：已完成自动备份」；已关闭，未伪造 |
| 打印预览取消 | `f1-27-print-preview.png`、`f1-28-back-from-preview.png` | 6 页预览；关闭后回到报表页 |

访客安全页的可见文案：

```text
仅家庭管理员可查看备份与恢复信息。
数据安全操作仅限家庭管理员，并需要再次验证身份。
无法查看备份
请切换至家庭管理员身份。
```

这证明：**管理员不会因为打开数据安全页就自动获得其他成员 PRIVATE 数据；访客也不能查看备份清单。**

## 2. 未捕获 / 未完成

| 要求状态 | 状态 | 原因 |
| --- | --- | --- |
| `NO_PERMISSION` 报表独立截图 | PARTIAL | 访客安全页是真实无权限状态；报表页没有独立 NO_PERMISSION 截图 |
| `SESSION_EXPIRED` | NOT TESTED | 尝试在登录 5 分钟后保存新账单；本次仍保存成功（余额减少 12.34），没有出现 PIN 对话框，不能写成已覆盖 |
| `AUTHORIZATION_REVOKED` | NOT TESTED | 未在 GUI 家庭中心完成授权/撤销 |
| `DATABASE_READ_ONLY` | NOT TESTED | 未对隔离库做只读注入 |
| `DATABASE_QUERY_FAILED` | NOT TESTED | 未做查询失败注入 |
| `EXPORT_FAILED` | NOT TESTED | 未做导出目录不可写注入 |
| `BACKUP_FAILED` | NOT TESTED | 未做备份目录不可写注入；手动备份本身未完成 |
| `RESTORE_INVALID_BACKUP` | NOT TESTED | 未做损坏备份恢复 |
| 访客写操作被拒绝 | NOT TESTED | 保存按钮在页面下方，自动点击落到了系统开始菜单；未得到产品错误框 |
| 深色 / 150% 失败状态 | NOT TESTED | 本轮未做失败态的主题/缩放矩阵 |

## 3. 视觉限制

- 截图是真实窗口的屏幕抓取，包含 Windows 标题栏/任务栏边缘；不是设计稿。
- 由于前台窗口锁，部分截图需要临时置顶；截图后已恢复非置顶。
- 失败对话框若自身 HWND 的 UIA 子节点为 0，使用截图 + 坐标点击；已用 DB 状态/日志二次确认结果。

## 4. 结论

**F3 PARTIAL。** 已证明访客不能查看备份/管理员数据；但 8 类故障视觉状态大部分未注入，不能写成“异常状态全部通过”。这些缺口是最终评级为 B 的原因之一。
