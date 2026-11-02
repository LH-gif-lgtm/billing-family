# 发行候选清单（Release Artifact Manifest）

日期：2026-11-02
源码提交：`0ae7ef2`
性质：**预发布候选**，不是正式发行批准。

## 1. 位置

```
%TEMP%\Billing-2.1.0-Final-Readiness-0ae7ef2\Billing
```

## 2. 关键文件

| 文件 | SHA-256 |
| --- | --- |
| `app/billing.jar` | `684715fc960efe26c389b405676b12c10eacbb27207ec08a318612946200af7e` |
| `Billing.exe` | `0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91` |
| `app/Billing.cfg` | `b8e92744866521f27801db0c50d1c657c672b9f422bfa94cfb34b12cac973c36` |
| `SHA256SUMS.txt` | 186 条，逐文件校验通过 |
| `BUILD_INFO.txt` | 构建命令、测试结果、哈希 |

## 3. 内容检查

- `app/`：31 个运行时 JAR + `billing.jar`；无 JUnit / opentest4j / apiguardian。
- `runtime/`：jlink 21.0.11，包含 `java.base/java.desktop/java.logging/java.sql/java.xml/java.management/java.naming/jdk.unsupported/java.scripting`；不含 `java.net.http`。
- Manifest：`Main-Class: com.billing.Launcher`，`Implementation-Version: 2.1.0`。
- 版本资源：`version=2.1.0`。
- `data/ backup/ export/ logs/ config/`：空。
- 无 `.java`、`.db`、Surefire 报告、测试夹具。
- EXE 未签名（Windows SmartScreen 可能提示）。

## 4. 一致性

- 候选 `.class` 与独立克隆 `0ae7ef2` 的 `target/billing.jar` 解包后逐字节一致。
- 归档哈希不同：Git 在工作区/克隆中对 CSS/FXML/pom 使用不同换行（LF/CRLF）；文本资源差异，非编译产物差异。
- 未声称 JAR 归档可逐字节复现。

## 5. 验证

| 项目 | 结果 |
| --- | --- |
| 主工作区 clean verify | 969 / 0 / 0 / 2 |
| 独立克隆 0ae7ef2 | 969 / 0 / 0 / 2 |
| CLI `check --full`（合成 Phase4 兼容账本） | PASS |
| CLI `stats` | 4 账户 / 66 分类 / 3 成员 / 145 账单 |
| `legacy-access-repair diagnose` | 0 缺口（兼容账本） |
| 备份 + 恢复 + 恢复后体检 | PASS |
| 受限 PATH / 无 JAVA_HOME / 中文+空格路径启动 | PASS |
| 干净 Windows 机器 22 步 | BLOCKED |

## 6. 未包含

- 未覆盖 `dist/Billing`；正式 dist 仍为 Phase 4 的 JAR `a10e6148…c8f3b`。
- 未创建 Phase 5 正式标签，未 push。
- 未生成安装程序（app-image 便携目录）。
- 未做代码签名。

## 7. 结论

候选可用于最终人工复验；不能作为正式发行包发布，直到用户批准并完成干净环境验收。
