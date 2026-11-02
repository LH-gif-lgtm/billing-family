# PHASE5 FINAL RISK REGISTER

> 日期：2026-11-02（RB 发行阻断清零轮）
> 代码 HEAD：`267a545`
> 原则：未知/未测就是未知/未测；不把 PARTIAL 写成 PASS。

## 1. 残余风险

| ID | 风险 | 等级 | 状态 | 影响 | 处理 |
| --- | --- | --- | --- | --- | --- |
| R-01 | F1 预算/固定账单/私人账单 GUI 新建未点击 | P3 | PARTIAL | 用户级创建链未完全证明 | 服务/报表已覆盖；后续补 GUI |
| R-02 | 数据库查询失败/只读未注入 | P3 | NOT TESTED | 数据库故障视觉态缺失 | 后续隔离库故障注入 |
| R-03 | 导出文件冲突未测 | P3 | NOT TESTED | 冲突处理未单独验证 | 用同名文件/只读目录补测 |
| R-04 | SQL 计数、FX 帧时间未测 | P3 | PARTIAL | 性能证据不完整 | 安全 JDBC 计数 + AnimationTimer |
| R-05 | T12 符号链接 NOT TESTED | P3 | NOT TESTED | Windows 权限限制 | 保留说明；不自动提权 |
| R-06 | Mimosa 运行时 inconclusive/partial | P3 | PARTIAL | 不能声明安全认证 | 最终 diff 0 findings；覆盖缺口仍在 |
| R-07 | 100K 峰值堆 563MB | P3 | OPEN | 大账本内存压力 | 继续观察 |
| R-08 | Phase 4 真实数据复制未测 | P3 | NOT TESTED | 旧库兼容只由合成 schema 证明 | 避免触碰正式数据；发行前人工复制验证 |
| R-09 | 正式发行未批准 | — | PENDING | 不能对外称正式版 | 等用户明确批准后再替换 dist/tag/push |

## 2. 本轮关闭的发行阻断项

| ID | 阻断项 | 处理 | 回归/证据 |
| --- | --- | --- | --- |
| C-01 | 单页 PDF 无产品入口 | 当前报表/完整报告打印范围，默认当前 | `ReportPrintLayoutTest`、1 页 PDF `第 1 / 1 页` |
| C-02 | 恢复成功后假失败 | 移除恢复后的 `reload()` | `BackupSettingAuditTest`、`rb3-restore-done.png` |
| C-03 | 打印预览持旧身份数据 | 会话清理监听关闭预览 | `rb5-preview-after-logout2.png` |
| C-04 | 成员/账户/转账/授权/备份恢复未 GUI | 真实 GUI 全链 | `rb2-*`/`rb3-*` 截图 + DB/审计 |
| C-05 | 会话过期/错误 PIN/取消未验证 | 真实 5 分钟等待 + PIN 路径 | `rb3-session-expired.png`、`rb3-reverify-*.png` |
| C-06 | 访客写拒绝未捕获 | 真实访客保存 | `rb5-guest-write-denied.png` |
| C-07 | 访客侧栏显示「本地管理员」 | 按角色更新 | 回归测试 `householdFooterReflectsTheCurrentRole` |
| C-08 | 编辑账单二次验证预检 | 保存前预检 | `TxnEditInteractionTest` |
| C-09 | 收支切换快捷分类不刷新 | 类型切换刷新快捷项 | `TxnUiViewModelTest` |
| C-10 | 账户可见范围/预检 | FAMILY/PRIVATE，默认 PRIVATE | `AccountsPageTest` |
| C-11 | 作废按钮一直禁用 | 绑定 `selectedItemProperty` | `TxnListInteractionTest` |
| C-12 | 关键词搜索 NULL remark | `IFNULL(remark,'') LIKE ?` | `TxnListInteractionTest` |

## 3. 安全边界

- 管理员不自动获得其他成员 PRIVATE 数据：真实 GUI 授权前/撤销后均验证；
- 访客不能查看备份/恢复信息，访客写拒绝：真实 GUI；
- 打印预览在身份退出后关闭；
- 未修改真实账本/备份、系统打印机/安全策略；
- Mimosa 0 findings 但扫描 partial，不声明安全认证。

## 4. 结论

无 P0/P1 阻断项。剩余为非阻断的 GUI/故障注入/观测缺口；评级 **A-**。
