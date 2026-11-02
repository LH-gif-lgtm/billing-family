# PHASE5 FINAL GUI 33-STEP ACCEPTANCE

> 日期：2026-11-02（FINAL ACCEPTANCE CLOSURE V3.0）
> 生产代码 HEAD：`a88e506a166a50cf8d2c833d6dbe5b8a4c84ce18`
> 结论：**30 PASS / 3 PARTIAL / 0 NOT TESTED**（共 33）。

## 1. 33 步矩阵

| # | 步骤 | 证据 | 判定 |
| ---: | --- | --- | --- |
| 1 | schema v2 / 20/34/8/2 | CLI + 候选启动 | PASS |
| 2 | 管理员登录 | 真实 UIA | PASS |
| 3 | 创建成员身份 | GUI 家庭中心新增 `GUI成员E` | PASS |
| 4 | 成员登录 | GUI 首次 PIN | PASS |
| 5 | 创建家庭账户 | GUI 可见范围 FAMILY | PASS |
| 6 | 新增收入 | GUI 500 元 | PASS |
| 7 | 新增支出 | GUI 150.50 元 | PASS |
| 8 | 新增转账 | GUI 100 元，余额 -100/+100，不计收支 | PASS |
| 9 | 编辑支出 | 99 → 199 | PASS |
| 10 | 作废支出 | 作废原因 + DB VOID | PASS |
| 11 | 撤销作废 | 状态筛选 + 撤销，DB NORMAL | PASS |
| 12 | 预算 | GUI 总预算更新 + 分类预算新建；金额/周期/取消/无效金额 | PASS |
| 13 | 固定账单 | GUI 新建规则、预览 12 期、生成待确认、确认后真实账单 | PASS |
| 14 | 成员私人账户 + 私人账单 | GUI 创建 PRIVATE 账户与 33 元私人账单 | PASS |
| 15 | 管理员不能看成员 PRIVATE | 列表/报表/CSV/XLSX 均无 33 元/成员私房钱 | PASS |
| 16 | 隐私授权 | GUI 账户授权给管理员；管理员可见账户；交易级授权仅服务 API | PARTIAL |
| 17 | 撤销授权 | GUI 撤销账户授权；管理员立即不可见；交易级撤销仅服务 | PARTIAL |
| 18 | 汇总报表 | 收入 12,000 / 支出 2,376 / 结余 9,624 | PASS |
| 19 | 分类报表 | 分类金额/占比/笔数 | PASS |
| 20 | 成员报表 | 成员金额/占比 | PASS |
| 21 | 结构报表 | 固定/非固定拆分与总支出可核对 | PASS |
| 22 | 账户资金流 | 4 账户/余额/流水 | PASS |
| 23 | 预算报表 | 总预算 3,000 / 分类 500 | PASS |
| 24 | 年度报表 | 12 个月趋势 | PASS |
| 25 | 授权明细 | XLSX 账单明细 Sheet | PASS |
| 26 | CSV 导出 | 5,800 bytes，无 B 私人数据 | PASS |
| 27 | XLSX 导出 | 12,529 bytes，8 Sheet，无 B 私人数据 | PASS |
| 28 | 手动备份 | GUI + PIN，MANUAL/VALID | PASS |
| 29 | 备份后变更 | GUI 新增账单，计数增加 | PASS |
| 30 | 恢复 | GUI 输入「恢复」+ PIN；计数/余额回退；PRE_RESTORE + 审计 | PASS |
| 31 | 恢复后重启 | 关闭/重启，数据保持 | PASS |
| 32 | Phase 4 数据复制 | Phase4 代码生成合成账本；2.1.0 打开，145 笔/4 账户/余额不变，报表/导出通过；原始 seed-demo 缺 resource_access，兼容样本需回填 | PARTIAL |
| 33 | 隔离临时数据 | 全程 `%TEMP%`，未触碰正式数据 | PASS |

## 2. 本轮新增 GUI 证据

- 预算：`v3-budget-invalid.png`、`v3-budget-saved.png`、`v3-budget-category-saved.png`。
- 固定账单：`v3-recurring-created.png`、`v3-recurring-pending.png`、`v3-recurring-confirmed.png`；DB 规则 3、待确认→`CONFIRMED`、真实账单 200 元。
- 私人账单：`v3-private-txn-saved.png`、`v3-private-admin-txn-list.png`、`v3-private-admin-report.png`；管理员报表支出 2,376 不含 B 私人 33。
- 导出冲突：`v3-export-conflict.png`；冲突文件 SHA 未变，新文件使用 `_2`。
- 只读数据库：`v3-db-readonly-login.png`；登录写入被拒，DB SHA 不变。
- Phase 4：`v3-phase4-dashboard2.png`、`v3-phase4-accounts2.png`、`v3-phase4-report2.png`。

## 3. 未闭环

1. 交易级授权/撤销只在服务层有 API，家庭中心 UI 只列账户/预算/目标；因此 16/17 为 PARTIAL。
2. Phase 4 `seed-demo` 原始演示库缺少 `resource_access` 行，直接打开会只显示默认账户；兼容测试使用了回填访问元数据的 Phase4 合成库。该演示命令的旧库兼容性需产品决策。
3. 数据库查询失败注入未得到“错误+可重试”状态：破坏 DB 头后 UI 仍从连接缓存显示旧数据，不能标记 PASS。
4. 损坏备份「直接恢复」未绕过列表执行；只测了纳入管理校验拒绝。

## 4. 结论

**30 PASS / 3 PARTIAL。** 预算、固定账单、私人账单三个原缺口已真实 GUI 闭环；交易级授权 UI 与 Phase4 seed-demo 访问元数据仍是残余，不能写成 33/33 全部 PASS。
