# BILLING V2 FINAL RELEASE READINESS REPORT

日期：2026-11-02
分支：`phase5-final-release-readiness`
最终代码提交：`0ae7ef2`
候选：`%TEMP%\Billing-2.1.0-Final-Readiness-0ae7ef2\Billing`

---

## 1. 执行摘要

本轮完成了 TXN 授权全链路、异步查询压力、旧账本安全收紧、性能/安全复核、全量回归、独立克隆和最终候选重建。

- 主工作区与独立克隆均 **969 tests / 0 failures / 0 errors / 2 skipped**。
- TXN grant/revoke 真实 GUI 通过；MEMBER-B 的列表、详情、搜索、报表、CSV、XLSX、打印预览均有证据；撤销后立即排除。
- 100 次 GUI 刷新、100 次页签切换、30 次失败恢复通过。
- 原始 Phase 4 账本的 155 项 UNKNOWN_OWNER 现在**永不自动写授权**；`apply 1 FAMILY` 写入 0，保持隔离。
- 最终候选 CLI 体检、备份/恢复、受限 PATH + 中文/空格路径启动通过。
- **干净 Windows 环境验证 BLOCKED**：本机没有可用虚拟机/干净用户会话。

**最终评级：B（仍需整改）。不能建议正式发行。** 核心产品可靠，但 R4 干净环境与若干 P2 覆盖缺口未闭环。

---

## 2. 最终 Git 基线

| 项目 | 值 |
| --- | --- |
| 原分支 | `phase5-professional-reports`，HEAD `f0b4ce5` |
| 工作分支 | `phase5-final-release-readiness` |
| 最终提交 | `0ae7ef2` |
| 工作区 | clean |
| Phase 4 标签 | `billing-phase4-final` → `488713a` |
| 正式 dist | 未覆盖；JAR `a10e6148…c8f3b` |
| 正式 tag / push | 未创建 / 未 push |

## 3. 本轮提交

```
0ae7ef2 docs(release): record blocked clean-environment verification
a405fe2 docs(release): record performance and security review
21cc1d8 fix(migration): keep unknown-owner legacy access isolated
40c6fdf docs(release): record R2 async query stress matrix
522bfc4 feat(auth): close txn grant/revoke visibility and cache gaps
95ad85b docs(release): record G0 git and artifact baseline
```

## 4. 全量测试

`mvn -B clean verify`：

```
Tests run: 969, Failures: 0, Errors: 0, Skipped: 2
BUILD SUCCESS
Surefire XML: 107
```

2 个 skipped 为 `BackupPathMigrationReconciliationTest` 的 T12-A/T12-B，Windows 无法创建符号链接。

## 5. 独立克隆

`git clone --local` → `0ae7ef2` → `mvn -B clean verify`：

```
Tests run: 969, Failures: 0, Errors: 0, Skipped: 2
BUILD SUCCESS
```

## 6. GUI 真实验收

33 步矩阵：**32 PASS / 1 PARTIAL / 0 NOT TESTED**（PARTIAL 为 Phase 4 原始账本）。其中本轮重跑：

- 管理员/成员登录；TXN 授权与撤销；MEMBER-B 列表/详情/搜索/报表/CSV/XLSX/打印预览；撤销后重登；管理员绕过检查；查询失败恢复；100 次刷新/页签切换。

未本轮重跑、沿用 V3 证据的步骤已在 `GUI_FINAL_ACCEPTANCE_MATRIX.md` 逐项标注。

## 7. 权限矩阵

| 身份/资源 | 自己 PRIVATE | 他人 PRIVATE 无授权 | 他人 PRIVATE 有 TXN 授权 | FAMILY |
| --- | --- | --- | --- | --- |
| owner | 可见 | — | — | 可见 |
| ADMIN | 自己的可见 | 不可见 | 授权后可见 | 可见 |
| MEMBER | 自己的可见 | 不可见 | 授权后可见 | 可见 |
| GUEST | 无写权限；读按 access | 不可见 | 按授权/角色 | 可见 |

- 列表/详情/报表/CSV/XLSX/打印均走同一授权查询门面。
- 撤销后 `requireView` 立即拒绝；页签缓存/打印预览/导出文件均有版本校验。

## 8. 历史兼容性

- 原始账本 SHA `800d0a78…a063`；155 项缺失：145 TXN + 3 ACCOUNT + 4 BUDGET + 3 RECURRING_RULE。
- owner 证据：0；145 笔 `txn.member_id` 全 NULL；account/budget/recurring 无 owner 列。
- 当前策略：UNKNOWN_OWNER **永不写**；`apply 1 FAMILY` 写入 0；原始账本保持只读隔离。
- A（seed-demo 生成器缺陷）确认；B（真实迁移漏回填）未复现；C（导入孤儿）交既有 import-repair。
- 事务失败回滚、幂等、快照、审计、备份/恢复均有测试/CLI 证据。

## 9. 异步竞态

- GUI 100 次刷新：avg 99.02 ms / P95 111.99 ms，0 异常。
- GUI 100 次页签切换：无错误对话框。
- GUI 30 次失败→恢复：30/30 进入 ERROR、30/30 恢复。
- Service 压力：100/100/50/50/30，avg 1.66 ms / P95 2.07 ms / peak 21 MB。
- 取消/重试 20 次、底层 I/O 故障：NOT TESTED / PARTIAL。

## 10. 性能

| 规模 | summary 中位/P95 | annual 中位/P95 | peak heap |
| --- | --- | --- | --- |
| 1K | 0 / 1 ms | 11 / 11 ms | 54 MB |
| 10K | 7 / 7 ms | 101 / 103 ms | 175 MB |
| 100K | 132 / 132 ms | 1186 / 1202 ms | 658 MB |

100K 专项 summary 511 ms、annual 3123 ms、XLSX 60 ms。SQL 次数、逐帧 UI 时间、冷启动未测量。

## 11. Windows 干净环境

- 无 Windows Sandbox、VirtualBox、VMware、Hyper-V 管理能力；干净账户无凭据。
- 仅完成受限 PATH（无 JAVA_HOME、PATH 仅 Windows）+ 中文/空格路径启动 smoke：PASS。
- 完整 22 步干净环境：**BLOCKED**。

## 12. 候选清单

- 路径：`%TEMP%\Billing-2.1.0-Final-Readiness-0ae7ef2\Billing`
- 94 MB，`data/ backup/ export/ logs/ config/` 为空
- 31 个运行时 JAR + billing.jar；无 JUnit/opentest4j/apiguardian
- `BUILD_INFO.txt`、`SHA256SUMS.txt` 186 条
- EXE 未签名

## 13. SHA-256

| 文件 | SHA-256 |
| --- | --- |
| `app/billing.jar` | `684715fc960efe26c389b405676b12c10eacbb27207ec08a318612946200af7e` |
| `Billing.exe` | `0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91` |
| `app/Billing.cfg` | `b8e92744866521f27801db0c50d1c657c672b9f422bfa94cfb34b12cac973c36` |

候选 `.class` 与克隆逐字节一致；资源 CRLF 差异导致归档哈希不同，未声称归档可复现。

## 14. 已修复缺陷

1. 报表失败/取消后导出/打印仍可用。
2. 报表页签缓存复用撤销前结果。
3. 打印预览可永久打印旧快照。
4. 导出先写文件后校验身份。
5. 详情窗口不随会话/权限变化关闭。
6. 列表/总览不随本地授权变化失效。
7. UNKNOWN_OWNER 可被显式写成 FAMILY。
8. 旧账本修复缺少动态回滚测试。
9. 页面缺少 `onHide` 生命周期，监听器可能泄漏。

## 15. 未解决问题

- 干净 Windows 环境（BLOCKED）。
- 跨进程实时撤销（P2）。
- 20 次取消/重试、数据库损坏/busy/只读/连接关闭（P2）。
- 真实打印 PDF（P2）。
- 33 步中部分步骤未本轮重跑（P2）。
- EXE 未签名（P3）。

## 16. NOT TESTED

- 干净机器首次初始化/普通用户/目录不可写/磁盘满/数据库被占用。
- 20 次取消与重试。
- 真实 v1→v2 漏回填样本。
- 真实打印 PDF（仅预览）。

## 17. BLOCKED

- R4 Windows 干净环境 22 步：BLOCKED，原因见第 11 节。

## 18. 风险等级

**B**：核心产品与授权链可靠，但发行环境门槛未完成，且存在 P2 覆盖缺口；不得建议正式发行。

## 19. 正式发行建议

**不建议现在正式发行。** 建议：

1. 提供干净 Windows 虚拟机/测试账户，完成 22 步；
2. 决定是否补做取消/重试、底层 I/O、真实 PDF；
3. 决定是否接受“受限 PATH smoke”替代干净环境；
4. 决定 EXE 是否签名；
5. 以上完成后再评估 A-/A。

## 20. 用户需要批准的操作

- 创建正式发行标签；
- 替换正式 `dist/Billing`；
- push；
- 发布安装包/候选；
- 对真实历史账本执行任何修复。

这些操作本轮均未执行。
