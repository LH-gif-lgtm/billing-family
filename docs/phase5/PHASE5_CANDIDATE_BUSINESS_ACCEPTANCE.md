# H6 候选包隔离业务验收

> 日期：2026-11-01
> 候选构建：`%TEMP%\billing-h6-candidate-src\dist\Billing`（从当时 HEAD 的 `git archive` 构建，未覆盖正式 dist）
> 隔离数据：`%TEMP%\billing-h6-business-*`、`%TEMP%\Billing-2.1.0-H6-GUI\Billing\data`
> 状态：**候选 JAR 业务链 33/33 PASS；真实窗口登录/关闭冒烟 PASS；完整 33 步 GUI 点击流未自动化，H6 总体 PARTIAL。**

---

## 1. 候选包

| 项 | 值 |
| --- | --- |
| 构建来源 | 当时 HEAD 的 `git archive` 副本 |
| 产物 | `dist\Billing` |
| 文件 | 185 个 |
| 运行 JAR | 32 个（billing.jar + 31 依赖） |
| 体积 | 94 MB |
| 版本 | Manifest / `billing-version.properties` = 2.1.0 |
| EXE SHA-256 | `0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91` |
| JAR SHA-256 | `e07add0b8dee339bf64b4836597572fac39de0c324915f722f84c4c578e89b77` |
| CFG SHA-256 | `b8e92744866521f27801db0c50d1c657c672b9f422bfa94cfb34b12cac973c36` |
| 测试依赖 | 无 junit/opentest4j/apiguardian |
| 签名 | 未签名（不伪造） |

---

## 2. 候选 JAR 33 步业务链

运行方式：

```bat
java -cp "target\test-classes;<candidate>\app\*" h6.H6Acceptance <candidate> <phase4-db>
```

`h6.H6Acceptance` 使用候选包 `app\*.jar` 中的生产类，不依赖项目 `target\classes`；
数据目录是 `%TEMP%\billing-h6-business-*`，不接触真实 `%LOCALAPPDATA%\Billing`。

实测：

```text
STEP 1  PASS schema v2 / 20 tables / 34 indexes / 8 triggers / 2 views
STEP 2  PASS admin login
STEP 3  PASS create member identity
STEP 4  PASS member login
STEP 5  PASS create family account
STEP 6  PASS create income
STEP 7  PASS create expense
STEP 8  PASS create transfer
STEP 9  PASS edit expense
STEP 10 PASS void expense
STEP 11 PASS unvoid expense
STEP 12 PASS budget
STEP 13 PASS recurring rule generate + confirm
STEP 14 PASS member private account + txn
STEP 15 PASS admin cannot see member private txn
STEP 16 PASS privacy grant allows admin
STEP 17 PASS privacy revoke removes admin access
STEP 18 PASS summary report
STEP 19 PASS category report
STEP 20 PASS member report
STEP 21 PASS structural report
STEP 22 PASS account flow
STEP 23 PASS budget report
STEP 24 PASS annual report
STEP 25 PASS authorized detail
STEP 26 PASS CSV export
STEP 27 PASS XLSX export + detail sheet
STEP 28 PASS backup
STEP 29 PASS post-backup mutation
STEP 30 PASS restore
STEP 31 PASS restore + reopen persistence
STEP 32 PASS phase 4 data copy opens/checks
STEP 33 PASS isolated temp data only
H6 CANDIDATE BUSINESS ACCEPTANCE: PASS, steps=33
```

关键证据：

- 管理员与成员分别登录；
- 家庭成员、私房钱账户、PRIVATE 交易；
- 管理员默认看不到成员 PRIVATE 交易；授权账户 + 交易后可见；撤销后再次不可见；
- 收入/支出/转账/修改/作废/撤销作废/预算/固定账单确认；
- 七个报表与授权明细；
- CSV、XLSX（含授权明细 Sheet）；
- 备份 → 新增账单 → 恢复 → 重启后账单数回到备份时；
- 复制正式 Phase 4 `dist/Billing/data/billing.db` 到临时目录，候选 schema v2 打开、体检 20/34/8/2；
- 数据路径断言在 `%TEMP%` 内，不是真实 `AppData\Local\Billing`。

---

## 3. 真实候选窗口

- 从候选目录启动 `Billing.exe`，真实 Windows 窗口标题：`家庭成员登录`；
- 登录页显示“我（家庭管理员）”“验收成员（普通成员）”；
- 错误日志 `logs\error.log` 0 字节；
- 窗口正常关闭，应用日志显示 `Billing 已关闭`；
- 截图：[h6-candidate-launch.png](../../screenshots/h6-candidate-launch.png)。

CLI：

```text
BillingCli check --full → 结构指纹一致 / 数据体检通过 / EXIT 0
BillingCli stats        → 账户 4 / 分类 66 / 成员 2 / 账单 5 / 备份 1
```

第二套独立安装：

- `%TEMP%\Billing-2.1.0-H6-GUI-2\Billing`；
- 独立 `initdb` + `check --full`，20/34/8/2、结构指纹一致、EXIT 0；
- 与第一套候选目录、数据目录互不共享。

---

## 4. 未完成 / 残余

1. 33 步是**候选 JAR 业务层**执行，不是 33 次 GUI 点击；GUI 只验证了真实候选窗口启动/登录页/关闭。
2. 未在候选 GUI 内逐项点击导出、打印、备份恢复、报表页签；这些由源码 UI 测试与 H6 业务层覆盖。
3. PDF 未在候选包内实测，见 H3 评估。
4. 未做两套候选同时安装并各自启动的并行截图；只做了第二个独立目录 initdb/check。
5. 候选包使用当时 HEAD；H8 会从最终测试 HEAD 重建最终候选，H6 数字不能直接当作最终候选哈希。

**结论：** 候选 JAR 业务链 33/33 PASS；候选真实窗口冒烟 PASS；H6 作为“完整 GUI 33 步验收”只能记 PARTIAL，不能写成 33 步 GUI PASS。
