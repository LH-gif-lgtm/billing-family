# PHASE5 FINAL RISK REGISTER

> 日期：2026-11-02（FINAL ACCEPTANCE CLOSURE V3.0）
> 代码 HEAD：`a88e506`
> 原则：未知/未测就是未知/未测；不把 PARTIAL 写成 PASS。

## 1. 未闭环风险

| ID | 风险 | 等级 | 状态 | 影响 | 处理 |
| --- | --- | --- | --- | --- | --- |
| R-01 | Phase 4 `seed-demo` 旧库缺 `resource_access` | P2 | **PARTIAL/风险** | 2.1.0 只显示默认账户，3 个账户及历史不可见 | 未自动迁移，避免把无 owner 数据暴露；需产品决策受控修复 |
| R-02 | 数据库查询失败仍显示缓存旧数据 | P2 | **FAIL** | 破坏 DB 头后刷新/切页仍显示旧金额，无错误/重试 | 需在查询失败时失效缓存并提示 |
| R-03 | 交易级授权无 GUI | P3 | PARTIAL | 家庭中心只能授权账户/预算/目标，TXN 仅服务 API | 决定是否加入产品 UI |
| R-04 | 损坏备份直接恢复未测 | P3 | NOT TESTED | 只测了纳入管理校验拒绝 | 后续绕过列表直接恢复 |
| R-05 | SQL 计数、FX 帧时间未测 | P3 | PARTIAL | 性能证据不完整 | 安全 JDBC 计数 + AnimationTimer |
| R-06 | T12 符号链接 NOT TESTED | P3 | NOT TESTED | Windows 权限限制 | 保留说明；不自动提权 |
| R-07 | Mimosa 运行扫描 partial/inconclusive | P3 | PARTIAL | 不能声明安全认证 | 最终 diff 0 findings；覆盖缺口仍在 |
| R-08 | 100K 峰值堆 563MB | P3 | OPEN | 大账本内存压力 | 继续观察 |
| R-09 | 正式发行未批准 | — | PENDING | 不能对外称正式版 | 等用户明确批准后再替换 dist/tag/push |

## 2. 本轮关闭

| ID | 项目 | 处理 | 证据 |
| --- | --- | --- | --- |
| C-01 | 单页 PDF 无入口 | 当前报表/完整报告打印范围 | 1 页 PDF `第 1 / 1 页`、6 页完整 PDF |
| C-02 | 恢复后假失败 | 移除恢复后的 reload | `BackupSettingAuditTest`、`rb3-restore-done.png` |
| C-03 | 打印预览旧身份 | 会话清理时关闭预览 | `rb5-preview-after-logout2.png` |
| C-04 | 预算 GUI 缺口 | GUI 总预算/分类预算 | `v3-budget-*` |
| C-05 | 固定账单 GUI 缺口 | GUI 规则/待确认/确认入账 | `v3-recurring-*`、DB |
| C-06 | 私人账单 GUI 缺口 | GUI PRIVATE 33 元，admin 不可见 | `v3-private-*`、导出无泄漏 |
| C-07 | 固定账单二次验证预检 | `RecurringController.openEditor` 先 PIN | 代码 + 真实 GUI 复测 |
| C-08 | 只读数据库 | 登录写入被拒，DB 不变 | `v3-db-readonly-login.png` |
| C-09 | 导出文件冲突 | 180 个预置文件，`_2` 新文件，无覆盖 | SHA 对比 |
| C-10 | 成员/账户/转账/授权/备份恢复 | 真实 GUI 全链 | `rb2-*`/`rb3-*` 截图 + DB/审计 |

## 3. 安全边界

- 管理员不自动获得其他成员 PRIVATE：账户/账单/报表/CSV/XLSX 实测；
- 访客不能看备份、不能写：真实 GUI；
- 打印预览身份退出即关闭；
- 未修改真实账本/备份、系统打印机/安全策略；
- Mimosa 0 findings 但扫描 partial，不声明安全认证。

## 4. 结论

核心功能可靠；Phase 4 seed-demo 旧库可见性、查询失败缓存旧数据、交易级授权 UI 三项仍需关闭。评级 **B**。
