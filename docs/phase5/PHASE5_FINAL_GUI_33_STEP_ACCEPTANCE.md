# PHASE5 FINAL GUI 33-STEP ACCEPTANCE

> 日期：2026-11-02（RB 发行阻断清零轮）
> 生产代码 HEAD：`267a545f28dd6830f4b49de20f14f125dd975b6b`
> 结论：**28 PASS / 3 PARTIAL / 1 NOT TESTED**；发行关键链已闭环，仍不是 33/33。

## 1. 执行矩阵（沿用 H6 原始 33 步）

| # | 原始步骤 | 执行方式 | 实际结果 | 判定 |
| ---: | --- | --- | --- | --- |
| 1 | schema v2 / 20 表 / 34 索引 / 8 触发器 / 2 视图 | CLI + 候选启动 | 20/34/8/2，指纹一致 | PASS |
| 2 | 管理员登录 | 真实 UIA 登录 | 进入家庭账本 | PASS |
| 3 | 创建成员身份 | 真实 GUI：家庭中心 → 新增成员 → 角色 → PIN | 创建 `GUI成员E`，PENDING | PASS |
| 4 | 成员登录 | 真实 GUI 首次设置 PIN | 普通成员登录成功 | PASS |
| 5 | 创建家庭账户 | 真实 GUI 新增账户，可见范围 FAMILY | `GUI家庭账户`，resource_access=FAMILY | PASS |
| 6 | 新增收入 | 真实表单 | 500 元，家庭银行卡/工资 | PASS |
| 7 | 新增支出 | 真实表单 | 150.50 元，家庭现金/买菜 | PASS |
| 8 | 新增转账 | 真实表单：转账 100 家庭银行卡→家庭现金 | 余额 -100/+100；不计收支 | PASS |
| 9 | 编辑支出 | 真实表单 99 → 199 | 列表显示 -199.00 | PASS |
| 10 | 作废支出 | 真实作废原因对话框 + 坐标确认 | DB `VOID`，余额/统计回退 | PASS |
| 11 | 撤销作废 | 真实状态筛选 + 撤销 + 确认 | DB `NORMAL` | PASS |
| 12 | 预算 | 合成预算 + 预算报表 | 未在本轮 GUI 新建预算 | PARTIAL |
| 13 | 固定账单生成/确认 | 合成规则 + 结构报表 | 未在本轮 GUI 新建/确认规则 | PARTIAL |
| 14 | 成员私人账户 + 私人账单 | GUI 创建 PRIVATE 账户；私人账单为合成前置 | 账户 `GUI私人账户` PRIVATE；账单未 GUI 新建 | PARTIAL |
| 15 | 管理员不能看成员 PRIVATE | 报表/账户合计 + 权限测试 | B/C 私人 33/44 不进入管理员报表 | PASS |
| 16 | 隐私授权 | 真实 GUI：B 授权账户给管理员 + PIN | privacy_grant 生效；管理员账户页出现 B 私房钱 | PASS |
| 17 | 撤销授权 | 真实 GUI：撤销 + PIN | revoked_at 写入；管理员账户页不再显示 | PASS |
| 18 | 汇总报表 | 真实报表页 | 收入 12,000 / 支出 2,176 / 结余 9,824 | PASS |
| 19 | 分类报表 | 真实页签 | 分类金额/占比/笔数 | PASS |
| 20 | 成员报表 | 真实页签 | 成员金额/占比 | PASS |
| 21 | 结构报表 | 真实页签 | 固定 2,000 / 弹性 426.50 | PASS |
| 22 | 账户资金流 | 真实页签 | 账户余额/期间可见流水 | PASS |
| 23 | 预算报表 | 真实页签 | 预算/已用/剩余/偏差 | PASS |
| 24 | 年度报表 | 真实页签 | 12 个月趋势 | PASS |
| 25 | 授权明细 | XLSX 账单明细 Sheet | 仅当前身份可见、未作废明细 | PASS |
| 26 | CSV 导出 | 真实点击 | 5,623 bytes，金额 12,000/2,099/9,901 | PASS |
| 27 | XLSX 导出 | 真实点击 | 12,445 bytes，8 Sheet | PASS |
| 28 | 手动备份 | 真实 GUI + 二次验证 | MANUAL 备份 286,720 bytes、txn 8、VALID | PASS |
| 29 | 备份后变更 | 真实 GUI 新增 50 元支出 | 账单 9、现金 851 | PASS |
| 30 | 恢复 | 真实 GUI：选择备份 → 输入「恢复」→ PIN | 账单回到 8、现金 901；PRE_RESTORE 8 笔；RESTORE 审计 SUCCESS | PASS |
| 31 | 恢复后重启 | 关闭 → 重启 → 登录 | 账单 8、现金 901、审计仍在 | PASS |
| 32 | Phase 4 数据复制打开 | 未执行 | 避免触碰正式数据；本轮用合成库 | NOT TESTED |
| 33 | 隔离临时数据 | 全程临时目录 | 数据路径、备份、导出均在 `%TEMP%` | PASS |

## 2. 本轮补充关键证据

- 打印范围选择：`rb2-print-scope-dialog.png`（当前报表：财务总览；默认当前）。
- 当前报表单页预览：`rb2-print-preview-overview.png`，页脚 `第 1 / 1 页`。
- 完整报告预览：`rb2-print-preview-full.png`，页脚 `第 1 / 6 页`。
- 成员创建：`rb2-member-created.png`；成员登录/隔离：`rb2-member-accounts.png`。
- 家庭账户可见性：`rb2-account-filled.png`；私人账户默认：`rb5-account-private-filled.png`。
- 转账前后：`rb2-transfer-filled.png`；DB `TRANSFER 100 2→3`。
- 授权/撤销：`rb3-grant-admin-sees.png`、`rb3-revoke-done.png`。
- 备份/恢复成功：`rb2-backup-created.png`、`rb3-restore-done.png`。
- 会话过期：`rb3-session-expired.png`；错误 PIN `rb3-reverify-wrong.png`；取消 `rb3-reverify-cancel.png`。
- 访客写拒绝：`rb5-guest-write-denied.png`，文案「你没有权限查看或修改…数据没有被修改」。

## 3. 未闭环

1. 预算/固定账单的 GUI 新建仍未点击（服务/报表已覆盖）。
2. 私人账单在 GUI 新建（私人账户已 GUI 创建）。
3. Phase 4 真实数据复制未执行（避免触碰正式数据）。
4. 数据库查询失败/只读故障未注入。
5. 导出文件冲突/任务失败后重试未单独截图。

## 4. 结论

**F1 关键发行链 PASS，完整 33 步仍为 PARTIAL（28/3/1）。** 不能写成 33/33 GUI 全部通过；但上一轮阻断发行的成员/账户/转账/授权/备份恢复/打印单页缺口已闭环。
