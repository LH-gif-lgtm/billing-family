# 发行候选清单（Release Artifact Manifest，V3 最终）

日期：2026-11-03
最终代码提交：`909a2dc`
性质：**预发布候选**，不是正式发行批准。

## 1. 位置

```
%TEMP%\Billing-2.1.0-Final-909a2dc\Billing
```

## 2. 哈希

| 文件 | SHA-256 |
| --- | --- |
| `app/billing.jar` | `fff521697b0e8d0ed8a8153f0856bb24aac1d1a87e56d7c32fe666993569994d` |
| `Billing.exe` | `0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91` |
| `app/Billing.cfg` | `b8e92744866521f27801db0c50d1c657c672b9f422bfa94cfb34b12cac973c36` |
| `SHA256SUMS.txt` | 186 条，全部 OK |
| `BUILD_INFO.txt` | 构建命令、测试、限制 |

## 3. 内容

- 31 个运行时 JAR + `billing.jar`；无测试依赖。
- jlink 21.0.11；无 `java.net.http`。
- Manifest `Main-Class: com.billing.Launcher`，版本 2.1.0。
- `data/ backup/ export/ logs/ config/` 为空。
- 无真实账本、无源码、无测试数据。
- EXE 未签名。

## 4. 一致性

- 候选 JAR 与克隆 `909a2dc`：567 entries，0 missing/extra，0 binary/content diff，13 个 CRLF 文本差异。
- 31 个运行时 JAR 名称和 SHA-256 与 `target/app` 完全一致。
- 证据：`evidence/r9/jar-content-diff.json`、`dependency-hash-diff.json`。

## 5. 验证

| 项目 | 结果 |
| --- | --- |
| 主工作区 clean verify | 970 / 0 / 0 / 2 |
| 独立克隆 909a2dc | 970 / 0 / 0 / 2 |
| CLI check --full | PASS |
| backup + restore + check | PASS |
| 单页 PDF | 1 页 A4，页脚 1/1 |
| 完整 PDF | 6 页 A4，页脚 1/6…6/6 |
| 受限 PATH/中文空格路径启动 | PASS |
| 干净 Windows 22 步 | BLOCKED |

## 6. 限制

- 未覆盖正式 `dist/Billing`，未创建标签，未 push。
- 干净环境 BLOCKED；33 步未全部本轮重跑；取消 20 次稳定性不足。
- EXE 未签名。

## 7. 结论

候选可用于人工复验；不能正式发布，等待用户批准。
