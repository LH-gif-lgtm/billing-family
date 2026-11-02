# PHASE5-TRUST-CLOSURE P6 — 候选包记录

日期：2026-11-02
性质：**预发布候选（pre-release candidate）**，不是正式发行批准。

## 1. 位置与内容

```
%TEMP%\Billing-2.1.0-Trust-Closure-Candidate-193ad97\Billing
```

- 版本：2.1.0
- Schema：V2（未升级）
- 源码提交：`193ad97`
- 体积：94 MB
- 结构：`Billing.exe` + `app/` + `runtime/` + 空 `data/ backup/ export/ logs/ config/`
- `BUILD_INFO.txt`：构建命令、测试结果、哈希
- `SHA256SUMS.txt`：186 个文件逐一 SHA-256

## 2. 关键哈希

| 文件 | SHA-256 |
| --- | --- |
| `app/billing.jar` | `65c6beae4610d2c01a4b07d31a803384191d5fe3498a4fc948fe9647f50410d3` |
| `Billing.exe` | `0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91` |
| `app/Billing.cfg` | `b8e92744866521f27801db0c50d1c657c672b9f422bfa94cfb34b12cac973c36` |

## 3. 验证

| 项目 | 结果 |
| --- | --- |
| 主工作区 `mvn clean verify` | 964 / 0 / 0 / 2，PASS |
| 独立克隆 `193ad97` `mvn clean verify` | 964 / 0 / 0 / 2，PASS |
| 候选 `BillingCli check --full`（合成 Phase 4 兼容账本） | PASS；20 表 / 34 索引 / 8 触发器 / 2 视图；结构指纹一致 |
| 候选 `BillingCli stats` | 4 账户 / 66 分类 / 3 成员 / 145 账单 / 1 作废 |
| 候选启动 smoke | PASS；Windows 11 显示「家庭成员登录」窗口，截图 `candidate-01-startup.png` |
| SHA256SUMS | 186 条，生成后未再修改文件 |

smoke 使用 `%TEMP%\V3-Phase4-Compat` 的合成账本，验证完成后已清空候选的 `data/ backup/ export/ logs/ config/`；交付目录不包含任何真实或合成账本。

## 4. 与源码的一致性

- 候选 JAR 来自主工作区 `mvn clean verify` 的 `target/billing.jar`；
- 独立克隆的 JAR 归档哈希不同，原因是克隆工作区 CSS/FXML/pom 为 CRLF；解包后所有 `.class` 条目逐字节一致；
- 候选不包含测试类、JUnit/opentest4j/apiguardian 依赖。

## 5. 明确未做

- 未覆盖正式 `dist/Billing`；
- 未创建 Phase 5 正式标签；
- 未 push；
- 未做正式发行批准；
- 未在无 JDK 的干净机器上重新执行完整 33 步验收（候选运行时自带 jlink，启动 smoke 已通过）。

## 6. 结论

候选包可用于最终人工复验；它对应提交 `193ad97`，测试与克隆均通过。正式发行仍需用户另行批准。
