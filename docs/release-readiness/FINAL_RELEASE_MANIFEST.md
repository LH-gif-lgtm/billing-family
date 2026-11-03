# Billing 2.1.0 — 最终发行清单

日期：2026-11-03

## 1. 候选位置

```
%TEMP%\Billing-2.1.0-Final-909a2dc\Billing
```

## 2. 源码对应

- 代码提交：`909a2dc`
- 最终文档 HEAD：`eeb5885`（仅文档）
- `909a2dc..eeb5885` 无 Java/FXML/CSS/pom/脚本/资源变化。

## 3. 文件与哈希

| 文件 | SHA-256 |
| --- | --- |
| `app/billing.jar` | `fff521697b0e8d0ed8a8153f0856bb24aac1d1a87e56d7c32fe666993569994d` |
| `Billing.exe` | `0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91` |
| `app/Billing.cfg` | `b8e92744866521f27801db0c50d1c657c672b9f422bfa94cfb34b12cac973c36` |
| `SHA256SUMS.txt` | 186 条，全部校验通过 |

## 4. 内容

- 31 个运行时 JAR + `billing.jar`。
- 无 JUnit / opentest4j / apiguardian。
- 无真实账本、测试数据库、备份、日志、源码。
- `data/ backup/ export/ logs/ config/` 为空。
- jlink 21.0.11 运行时；无 `java.net.http`。
- 版本 2.1.0；Schema V2。
- EXE 未签名。

## 5. 启动与冒烟

- 受限 PATH、无 `JAVA_HOME`、中文+空格路径：登录窗口显示 PASS。
- CLI `check --full`：PASS（20 表/34 索引/8 触发器/2 视图）。
- 备份 + 恢复 + 恢复后体检：PASS。
- 单页 PDF：1 页 A4，页脚 1/1。
- 完整 PDF：6 页 A4，页脚 1/6…6/6。
- SHA256SUMS 逐文件校验通过。

## 6. 一致性

- 候选 JAR 与克隆 `909a2dc`：567 entries，0 binary/content diff，13 个 CRLF 文本差异。
- 31 个运行时 JAR 与 `target/app` 名称/SHA 完全一致。

## 7. 未执行

- 正式 `dist/Billing` 未覆盖。
- Phase 5 正式标签未创建。
- 未 push。
- 未签名、未发布安装包。
