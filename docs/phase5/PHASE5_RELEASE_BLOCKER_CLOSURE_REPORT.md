# PHASE5 RELEASE BLOCKER CLOSURE REPORT

> **历史记录：** 本轮 A- 结论已被 `PHASE5_V3_FINAL_ACCEPTANCE_REPORT.md` 取代。V3 在补齐预算/固定账单/PRIVATE 账单 GUI 后，发现 Phase4 seed-demo 访问元数据、查询失败缓存旧数据、交易级授权 UI 三个未闭环项，最终评级为 **B**。

> 日期：2026-11-02
> 任务：BILLING V2.0 — PHASE5-RELEASE-BLOCKER-CLOSURE-01
> 版本：Billing 2.1.0
> 生产代码 HEAD：`267a545f28dd6830f4b49de20f14f125dd975b6b`
> 最终候选：`%TEMP%\Billing-2.1.0-Release-Blocker-Candidate-267a545\Billing`
> **最终评级：A-（发行候选质量通过，保留 4 项非阻断残余）**

## 1. 评级依据

**A-：**

- 上一轮阻断发行的产品能力缺口已闭环：打印当前报表/完整报告、独立单页 PDF、手动备份/恢复、成员创建/登录、账户可见性、转账、授权/撤销、会话过期二次验证、无权限/导出/备份/无效备份失败态；
- 恢复成功后「数据库连接已关闭、数据没有被修改」的假失败已修复并有回归测试；
- 访客/普通成员侧边栏错误显示「本地管理员」已修复；
- 打印预览在身份切换/退出时立即关闭，不再保留旧身份报表快照；
- 全量回归 960 / 0 / 0 / 2，独立克隆相同；最终候选从该 HEAD 重建，SHA 全对；
- 没有 P0/P1 数据破坏、权限泄露、核心金额错误或候选与源码不一致。

**不是 A：**

- F1 完整 33 步仍为 28 PASS / 3 PARTIAL / 1 NOT TESTED；
- 预算/固定账单的 GUI 新建、私人账单 GUI 新建、Phase 4 真实数据复制未做；
- 数据库查询失败/只读、导出文件冲突未注入；
- SQL 执行计数、FX 帧时间未测；
- T12-A/T12-B 仍 NOT TESTED；Mimosa 0 findings 但扫描仍 partial/inconclusive。

**不是 B：** 上一轮 B 的发行阻断项（单页 PDF、恢复假失败、成员/账户/转账/授权/备份恢复、关键失败态）已实际关闭，不再是「有条件通过」。

**不是 C/D：** 没有账本破坏、恢复失败无法回滚、权限泄露、导出泄露、候选来源不明等证据。

## 2. 本轮关闭的发行阻断项

| 阻断项 | 处理 | 证据 |
| --- | --- | --- |
| 单页 PDF 无入口 | 报表打印增加「当前报表 / 完整报告」，默认当前 | `rb2-print-scope-dialog.png`、`Billing-F2-Final-single-1page.pdf` |
| 打印预览持旧身份数据 | 注册 SecuritySession 清理监听，身份切换/退出即关闭预览 | `rb5-preview-after-logout2.png` + 窗口枚举 |
| 恢复成功后假失败 | 移除恢复后的 `reload()`（恢复已关闭数据库） | `rb3-restore-done.png`、`BackupSettingAuditTest` 回归 |
| 成员创建/登录未 GUI | 家庭中心新增成员 + 首次 PIN；成员登录 | `rb2-member-created.png`、`rb2-member-accounts.png` |
| 账户可见性未 GUI | 新增账户选择 FAMILY/PRIVATE；默认 PRIVATE | `rb2-account-filled.png`、`rb5-account-private-filled.png` |
| 转账未 GUI | 真实转账 100 家庭银行卡→家庭现金 | DB `TRANSFER`、余额 29,900/1,001、收支不变 |
| 授权/撤销未 GUI | B 授权账户给管理员；管理员可见；B 撤销后不可见 | `rb3-grant-admin-sees.png`、`rb3-revoke-done.png` |
| 手动备份/恢复未 GUI | 真实备份、加账、恢复、PRE_RESTORE、审计、重启 | `rb2-backup-created.png`、`rb3-restore-done.png`、DB/审计 |
| 会话过期未 GUI | 真实等待 5 分钟后保存，出现 PIN 对话框；错误/取消/正确路径 | `rb3-session-expired.png`、`rb3-reverify-*.png` |
| 导出/备份/无效备份失败态 | 隔离目录注入；真实错误文案；DB 不变 | `rb3-export-failed.png`、`rb3-backup-failed.png`、`rb3-badbackup-result.png` |
| 访客写拒绝 | 真实访客保存，拒绝且无写入 | `rb5-guest-write-denied.png` |
| 访客侧栏身份错误 | 按角色显示普通成员/访客 | `rb2-member-accounts.png`、回归测试 |

## 3. F1 真实 GUI 33 步

**28 PASS / 3 PARTIAL / 1 NOT TESTED。**

- PASS：schema、管理员登录、成员创建/登录、家庭/私人账户创建、收入、支出、转账、编辑、详情、作废、撤销作废、搜索、筛选、家庭可见性、管理员看不到他人 PRIVATE、授权、撤销、七个报表、期间/比较期、CSV/XLSX、手动备份、备份后变更、恢复、重启、隔离数据。
- PARTIAL：预算 GUI 新建、固定账单 GUI 新建、私人账单 GUI 新建。
- NOT TESTED：Phase 4 真实数据复制打开（避免触碰正式数据）。

详见 `PHASE5_FINAL_GUI_33_STEP_ACCEPTANCE.md`。

## 4. F2 PDF

- **单页 PASS**：`Billing-F2-Final-single-1page.pdf`，1 页 A4，页脚 `第 1 / 1 页`，仅财务总览；SHA `924af4b2…`；
- **完整报告 PASS**：`Billing-F2-Final-multi.pdf`，6 页 A4，每页页眉/页脚/页码，第 2–6 页续页表头；SHA `4c6845e5…`；
- 两个作业均由 Microsoft Print to PDF 独立生成，未把多页第一页冒充单页。

详见 `PHASE5_PDF_FINAL_ACCEPTANCE.md`。

## 5. F3 异常状态

已 PASS：无权限页、访客写拒绝、会话过期/错误 PIN/取消/正确 PIN、导出不可写、备份不可写、无效备份、恢复成功、恢复后重启、打印预览身份失效。

仍 NOT TESTED：数据库查询失败/只读、导出文件冲突、损坏备份直接恢复、深色/150% 失败态。

详见 `PHASE5_FAILURE_VISUAL_ACCEPTANCE.md`。

## 6. F4/F5

- `ReportCenterController` 仍 1,233 行/136 注入点；本轮新增打印范围选择，未做无证据重写。
- 修复：恢复假失败、侧栏身份错误、打印预览身份失效。
- 性能沿用 100K 实测：summary 152ms、结构 895ms、账户 822ms、年度 1,443ms，峰值堆 563MB，GC 后 8MB。
- SQL 执行计数、FX 帧时间仍未测。

## 7. 回归与候选

| 项 | 值 |
| --- | ---: |
| 全量测试 | **960 / 0 / 0 / 2** |
| Surefire XML | 105 |
| 独立克隆 `267a545` | 960 / 0 / 0 / 2，BUILD SUCCESS |
| 候选文件 | 187（186 SHA） |
| app JAR | 31 |
| 体积 | 94 MB |
| EXE SHA-256 | `0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91` |
| JAR SHA-256 | `e17d8560c15cae827b4579adce1320f2f1a55dd588ca8e55521a9f5df78d65eb` |
| CFG SHA-256 | `b8e92744866521f27801db0c50d1c657c672b9f422bfa94cfb34b12cac973c36` |
| SHA 校验 | 全部 OK |
| 签名 | NotSigned（未伪造） |
| 隔离冒烟 | 登录窗口、error.log 0、正常关闭；CLI check --full 20/34/8/2 EXIT 0 |

## 8. 残余

1. F1 三个 PARTIAL（预算/固定账单/私人账单 GUI 新建）与 Phase 4 数据复制 NOT TESTED。
2. 数据库查询失败/只读、导出冲突未注入。
3. SQL 计数/FX 帧时间未测。
4. T12 符号链接 NOT TESTED。
5. Mimosa 最终 diff 0 findings，但运行扫描仍 inconclusive/partial；不声明安全认证。
6. 100K 峰值堆 563MB，需继续观察。
7. 正式 `dist/Billing`、Phase 5 标签、push 未执行。

## 9. 发行建议

**A-：建议进入正式发行审批。** 正式替换 `dist/Billing`、创建 Phase 5 标签、push 仍需用户明确批准；本报告不等于正式发行。
