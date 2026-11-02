# G16 — 最终全量回归与候选重建

日期：2026-11-02
最终文档 HEAD：`a80a89f`（仅文档）
候选代码提交：`5a05bc2`
候选：`%TEMP%\Billing-2.1.0-Final-5a05bc2\Billing`

## 1. 主工作区

```
mvn -B clean verify
Tests run: 970, Failures: 0, Errors: 0, Skipped: 2
BUILD SUCCESS
Surefire XML: 108
```

2 个 skipped 仍为 `BackupPathMigrationReconciliationTest` T12-A/T12-B（Windows 无法创建符号链接）。

## 2. 独立克隆

`git clone --local` → `5a05bc2`：

```
Tests run: 970, Failures: 0, Errors: 0, Skipped: 2
BUILD SUCCESS
```

## 3. 候选一致性

- 候选 JAR：567 entries；与克隆 JAR 相比 0 missing / 0 extra / 0 binary diff / 0 content diff；13 个文本文件仅 CRLF 换行差异。
- 运行时依赖：31/31，名称与 SHA-256 与 `target/app` 完全一致。
- 机器可读证据：`evidence/g16/jar-content-diff.json`、`dependency-hash-diff.json`。

## 4. 候选哈希

| 文件 | SHA-256 |
| --- | --- |
| `app/billing.jar` | `e3c200360bf66940fd3d4e0ab2db41dae2e98315706af8989dbbb085dfc0e040` |
| `Billing.exe` | `0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91` |
| `app/Billing.cfg` | `b8e92744866521f27801db0c50d1c657c672b9f422bfa94cfb34b12cac973c36` |
| `SHA256SUMS.txt` | 186 条，全部 OK |

## 5. 候选冒烟

- CLI `check --full`：PASS（20/34/8/2，结构指纹一致）；
- CLI `stats`：4 账户 / 66 分类 / 3 成员 / 145 账单 / 1 作废；
- backup + restore + 恢复后 `check --full`：PASS；
- 受限 PATH / 无 JAVA_HOME / 中文+空格路径启动：PASS；
- 单页 PDF：1 页 A4，页脚 `第 1 / 1 页`，SHA `0ed53b91…8b0a`；
- 完整 PDF：6 页 A4，页脚 1/6…6/6，SHA `4986df9c…31a9`。

说明：单页 PDF 驱动进程在文件已生成后因保存对话框 watcher 超时返回非 0；PDF 本身经 pypdf 验证有效。该异常已记录，不写成“无异常”。

## 6. 结论

最终候选 `5a05bc2` 与源码/克隆一致，回归 970/0/0/2，核心冒烟与 PDF 通过。干净 Windows 环境仍 BLOCKED，G16 不能单独构成 A 级依据。
