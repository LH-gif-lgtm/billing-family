# PHASE5-TRUST-CLOSURE P6 — 全量回归与独立克隆

日期：2026-11-02
提交：`193ad97`（`feat(trust): close stale-cache, legacy access and txn authorization gaps`）

## 1. 主工作区

命令：

```
mvn -B clean verify
```

结果：

```
Tests run: 964, Failures: 0, Errors: 0, Skipped: 2
BUILD SUCCESS
Total time: 02:54 min
```

- Surefire XML：106 个
- 基线：960 tests / 105 XML；本轮新增 4 个测试（Dashboard/TxnList/Family/Phase4E 扩展 + LegacyAccessRepairServiceTest 新增 1 个类）
- 跳过 2 个：Windows 符号链接权限相关，沿用基线，不是本轮新增

## 2. 独立克隆

```
git clone --local C:\Users\L.L\Desktop\billing %TEMP%\billing-trust-clone
cd %TEMP%\billing-trust-clone
git rev-parse --short HEAD   # 193ad97
mvn -B clean verify
```

结果：

```
Tests run: 964, Failures: 0, Errors: 0, Skipped: 2
BUILD SUCCESS
Total time: 02:57 min
```

## 3. 架构约束

`ArchitectureTest` 10/10 PASS，包括：

- SQL 只允许出现在数据访问层；
- 无网络代码；
- 金额不用浮点；
- 分层依赖约束。

本轮 `LegacyAccessScanRepository` 把 SQL 从 service 移入 repository，修复了第一次 `clean verify` 的架构失败（当时 964 tests / 1 failure）。修复后重跑通过。

## 4. 构建产物

- 主工作区 `target/billing.jar`：`65c6beae4610d2c01a4b07d31a803384191d5fe3498a4fc948fe9647f50410d3`
- 独立克隆 `target/billing.jar`：`b387244d9ba954a52781390d790122c1970351cf74c49faff72ff5dede22804f`
- 差异原因：Git 在克隆工作区把文本资源（CSS/FXML/pom）按 CRLF 检出；解包后所有 `.class` 条目逐字节一致，`diff -r`（排除文本资源/META-INF）返回 0。
- 因此“候选与源码一致”按**编译产物与提交源码**成立，不声称归档字节可复现。

## 5. 结论

主工作区与独立克隆均 964/0/0/2 通过，架构约束通过。回归结论 **PASS**。
