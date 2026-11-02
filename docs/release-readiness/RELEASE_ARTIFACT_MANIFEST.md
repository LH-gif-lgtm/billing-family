# 发行候选清单（Release Artifact Manifest）

日期：2026-11-02
最终 HEAD：`5a05bc2`
性质：**预发布候选**，不是正式发行批准。

## 1. 位置

```
%TEMP%\Billing-2.1.0-Final-5a05bc2\Billing
```

## 2. 关键文件

| 文件 | SHA-256 |
| --- | --- |
| `app/billing.jar` | `e3c200360bf66940fd3d4e0ab2db41dae2e98315706af8989dbbb085dfc0e040` |
| `Billing.exe` | `0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91` |
| `app/Billing.cfg` | `b8e92744866521f27801db0c50d1c657c672b9f422bfa94cfb34b12cac973c36` |
| `SHA256SUMS.txt` | 186 条，全部校验通过 |
| `BUILD_INFO.txt` | 构建命令、测试结果、哈希 |

## 3. 内容检查

- `app/`：31 个运行时 JAR + `billing.jar`；无 JUnit / opentest4j / apiguardian。
- `runtime/`：jlink 21.0.11；不含 `java.net.http`。
- Manifest：`Main-Class: com.billing.Launcher`，`Implementation-Version: 2.1.0`。
- 版本资源：`version=2.1.0`。
- `data/ backup/ export/ logs/ config/`：空。
- 无 `.java`、`.db`、Surefire 报告、测试夹具、真实账本。
- EXE 未签名。

## 4. 一致性

- 候选 JAR 567 entries；与独立克隆 `5a05bc2` JAR：0 missing / 0 extra / 0 binary diff / 0 content diff；13 个文本文件仅 CRLF 差异。
- 31 个运行时 JAR 名称和 SHA-256 与 `target/app` 完全一致。
- 机器可读报告：`evidence/g16/jar-content-diff.json`、`dependency-hash-diff.json`。
- 不声称 JAR 归档可逐字节复现。

## 5. 验证

| 项目 | 结果 |
| --- | --- |
| 主工作区 clean verify | 970 / 0 / 0 / 2 |
| 独立克隆 5a05bc2 | 970 / 0 / 0 / 2 |
| CLI check --full | PASS |
| CLI stats | 4 账户 / 66 分类 / 3 成员 / 145 账单 |
| backup + restore + check | PASS |
| 单页 PDF | 1 页 A4，SHA `0ed53b9117b8256d96693118dbe12407f6c277ffa06b9ddcf239c141f6618b0a` |
| 完整 PDF | 6 页 A4，SHA `4986df9c4de67fc8b6f5f7c0cc613ea850dfb007e5df604170915ff7df9d31a9` |
| 受限 PATH / 中文+空格路径启动 | PASS |
| 干净 Windows 机器 22 步 | BLOCKED |

## 6. 未包含 / 未执行

- 未覆盖正式 `dist/Billing`（仍为 Phase 4 JAR `a10e6148…c8f3b`）。
- 未创建 Phase 5 正式标签，未 push。
- 未生成安装程序，未代码签名。
- 干净环境验收 BLOCKED。

## 7. 结论

候选可用于最终人工复验；不能作为正式发行包发布，直到用户批准并完成干净环境验收。
