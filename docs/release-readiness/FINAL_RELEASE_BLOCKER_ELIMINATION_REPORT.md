# BILLING FINAL RELEASE BLOCKER ELIMINATION REPORT (V2.0)

日期：2026-11-02
分支：`phase5-final-release-readiness`
最终文档 HEAD：本轮最终文档提交（以 `git log` 为准）
候选代码提交：`5a05bc2`
最终候选：`%TEMP%\Billing-2.1.0-Final-5a05bc2\Billing`

---

## 1. 最终 Git HEAD

- 最终文档 HEAD：本轮最终文档提交（见 `git log`）；工作区 clean。
- 候选代码提交 `5a05bc2`；`5a05bc2..HEAD` 只有文档/证据新增，无 Java/FXML/CSS/pom/脚本/资源变化。
- 代码提交链：`522bfc4`（授权）→ `21cc1d8`（旧账本）→ `f593dca`（外部撤销）→ `dba2cdd`（连接关闭测试）→ `5a05bc2`（G15 文档）→ 后续 G17 文档。
- 正式 `dist/Billing` 未覆盖；未创建 Phase 5 标签；未 push。

## 2. 候选构建提交

- 候选从 `5a05bc2` 的代码树构建；最终 HEAD `a80a89f` 仅文档变化。
- JAR 包含 G10 详情/打印重新鉴权与 G11 连接关闭测试相关代码。
- 候选构建后立即验证 31/31 运行时 JAR，防止再次出现 G9 的缺包。

## 3. 代码树一致性

- 候选 JAR 567 entries；与独立克隆 `5a05bc2` JAR：0 missing / 0 extra / 0 binary diff / 0 content diff。
- 13 个文本文件仅 CRLF 换行差异。
- 31 个运行时 JAR 名称和 SHA-256 与 `target/app` 完全一致。
- 证据：`evidence/g16/jar-content-diff.json`、`dependency-hash-diff.json`。

## 4. 全量测试

```
mvn -B clean verify
Tests run: 970, Failures: 0, Errors: 0, Skipped: 2
BUILD SUCCESS
Surefire XML: 108
```

2 skipped 为 T12-A/T12-B 符号链接权限，沿用并单独说明。

## 5. 独立克隆

`5a05bc2` 独立克隆：970 / 0 / 0 / 2，BUILD SUCCESS；与主工作区一致。

## 6. TXN 授权证据

- A 授权 B：GUI 成功，DB grant 写入。
- B：列表、详情、搜索、报表、CSV、XLSX、打印预览通过；报表 ¥206.77。
- A 撤销：GUI 成功；B 重登后列表/搜索为空，报表 ¥138.88，CSV/XLSX 不含 67.89。
- 管理员：列表/报表/CSV 不含 A/B 私人数据。
- 单实例测试：第二实例显示“Billing 已在运行”并退出。
- 外部 DB 撤销：B 详情焦点回归自动关闭；列表刷新无行；打印预览点击打印被阻止（`STALE_PRINT_BLOCKED=True`）。
- 证据：`TXN_AUTHORIZATION_ACCEPTANCE.md`、`G10_MULTI_SESSION_REVOCATION.md`、`evidence/g10`。

## 7. 异步竞态

- 100 次 GUI 刷新：0 异常，avg 99.02 ms / P95 111.99 ms。
- 100 次页签切换：无错误对话框。
- 30 次失败恢复：30/30 ERROR、30/30 恢复。
- Service：100/100/50/50/30，avg 1.66 ms / P95 2.07 ms / peak 21 MB。
- 取消 20 次：500K 账本上未命中取消按钮，NOT TESTED。
- 连接关闭：PASS；busy/只读/损坏/超时：NOT TESTED。
- 证据：`ASYNC_QUERY_STRESS_REPORT.md`、`G11_ASYNC_IO_CLOSURE.md`。

## 8. 历史账本兼容性

- 155 项：145 TXN + 3 ACCOUNT + 4 BUDGET + 3 RECURRING_RULE。
- 原始账本 owner 证据为 0；UNKNOWN_OWNER 永不自动写。
- `apply 1 FAMILY` 写入 0，保持隔离。
- 事务中途失败回滚、幂等、快照、审计、备份/恢复、`check --full` 通过。
- 证据：`PHASE4_COMPATIBILITY_AUDIT.md`、`evidence/r3`。

## 9. PDF 验收

最终候选：

| 文件 | 页数 | 尺寸 | 页脚 | SHA-256 |
| --- | --- | --- | --- | --- |
| `report-single.pdf` | 1 | 595.32×841.92 pt | 第 1 / 1 页 | `0ed53b91…8b0a` |
| `report-full.pdf` | 6 | 595.32×841.92 pt | 第 1/6…6/6 页 | `4986df9c…31a9` |

单页驱动在文件生成后 watcher 超时返回 1；PDF 经 pypdf 验证有效，未写成“无异常”。
未测：空账本、超长名称、深色、150%、取消、保存失败。

## 10. 33 步 GUI 矩阵

- 本轮真实 PASS：13
- 本轮 PARTIAL：3
- 仅 V3 历史证据、未本轮重跑：17
- 本轮 FAIL：0

因此不能宣称 33/33 本轮通过。详见 `G13_GUI_FINAL_REVALIDATION.md`。

## 11. Windows 环境

- 无 Windows Sandbox、VirtualBox、VMware、Hyper-V 管理权限、可登录干净用户。
- 最终候选受限 PATH + 无 JAVA_HOME + 中文/空格路径启动：PASS。
- 完整 22 步干净环境：**BLOCKED**。

## 12. 性能

- 1K/10K/100K 报表矩阵：100K summary 132 ms、annual 1186 ms、peak 658 MB。
- 100K 专项 summary 511 ms、annual 3123 ms、XLSX 60 ms。
- SQL 次数、逐帧 UI、冷启动未测量。

## 13. 安全扫描

- Mimosa deep scan `scan-2026-11-02T15-28-30.126Z-7748b73b8cac`：0 findings，依赖风险 0，completion=completed。
- seal：`sha256:c983a74cf658c0ee4fa9ce234da0628c6940bc2c6652a5855b9077b46b3797c1`。
- 不宣称安全认证。

## 14. 候选包哈希

| 文件 | SHA-256 |
| --- | --- |
| `app/billing.jar` | `e3c200360bf66940fd3d4e0ab2db41dae2e98315706af8989dbbb085dfc0e040` |
| `Billing.exe` | `0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91` |
| `app/Billing.cfg` | `b8e92744866521f27801db0c50d1c657c672b9f422bfa94cfb34b12cac973c36` |
| `SHA256SUMS.txt` | 186 条，全部 OK |

## 15. 未解决风险

- 干净环境 BLOCKED（发行门槛）。
- 33 步 17 项未本轮重跑。
- 取消/重试、底层 I/O、PDF 异常场景未覆盖。
- 外部修改后列表不刷新仍显示旧行（详情/打印有兜底）。
- 单页 PDF watcher 退出码异常（PDF 本身有效）。
- EXE 未签名；仅 app-image。

## 16. 最终评级

**B（仍需整改）。**

理由：核心授权链、旧账本隔离、PDF、回归、候选一致性均通过；但干净 Windows 环境 BLOCKED，33 步未全部本轮重跑，取消/底层 I/O/PDF 异常未覆盖。按既定标准不能因其他测试通过自动升 A。

## 17. 是否建议正式发行

**不建议现在正式发行。**

## 18. 需要用户批准

1. 提供干净 Windows 虚拟机/测试账户；
2. 决定是否接受受限 PATH smoke 替代干净环境；
3. 决定是否补做 17 项 GUI 重跑、取消/重试、底层 I/O、PDF 异常；
4. 决定 EXE 是否签名；
5. 正式标签、替换 `dist/Billing`、push、发布安装包。

以上均未执行。
