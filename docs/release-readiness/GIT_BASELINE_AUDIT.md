# G0 — Git 与发行基线审计

日期：2026-11-02
执行分支：`phase5-final-release-readiness`

## 1. Git 基线

| 项目 | 实际值 |
| --- | --- |
| 审计前分支 | `phase5-professional-reports` |
| 审计前 HEAD | `f0b4ce5` |
| 代码提交 | `193ad97` |
| 工作区 | clean |
| index | clean |
| 未跟踪文件 | 无（仅本地 ignored 构建日志/缓存） |
| 新工作分支 | `phase5-final-release-readiness` |

最近提交：

```
f0b4ce5 docs(trust): record final acceptance, regression and candidate evidence
193ad97 feat(trust): close stale-cache, legacy access and txn authorization gaps
1a152f3 docs(acceptance): record V3 final closure and B verdict
a88e506 fix(recurring): preflight recent verification before opening rule editor
```

标签：

```
billing-phase2-complete
billing-phase3-complete
billing-phase3-dashboard-v1
billing-phase4-complete
billing-phase4-final -> 488713a
billing-phase4c-stability-checkpoint
billing-pre-v2-upgrade
```

## 2. 正式 dist

未修改。实际哈希：

- `dist/Billing/Billing.exe`：`91278cf485faa282b419a3a6664b1fd1a237b4578129c6870ec88ea6ae27c053`
- `dist/Billing/app/billing.jar`：`a10e614836ff4271b35b1d8e220648135338aec61e7fd7024330bdc51edc8f3b`
- `dist/Billing/app/Billing.cfg`：`dc7923206e1fa33488ff1a50087c69df9a7329523a8eae1df5bc7d1a75beab2e`

`dist/Billing/data` 存在历史账本文件，本轮不得读写或覆盖。

## 3. 旧候选包

`%TEMP%\Billing-2.1.0-Trust-Closure-Candidate-193ad97\Billing`

- JAR：`65c6beae4610d2c01a4b07d31a803384191d5fe3498a4fc948fe9647f50410d3`
- EXE：`0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91`
- CFG：`b8e92744866521f27801db0c50d1c657c672b9f422bfa94cfb34b12cac973c36`
- `SHA256SUMS.txt`：186 行，`sha256sum -c` 全部 OK
- `data/ backup/ logs/` 为空；无测试依赖
- Manifest：`Implementation-Version: 2.1.0`，`Main-Class: com.billing.Launcher`
- 结论：可作为历史基线，但**不是最终候选**；最终候选必须从本轮最终提交重建。

## 4. 测试基线

- Surefire XML：106
- 汇总：964 tests / 0 failures / 0 errors / 2 skipped
- skipped 明细：`BackupPathMigrationReconciliationTest` 的 T12-A/T12-B；Windows 无 `SeCreateSymbolicLinkPrivilege`，`Assumptions.assumeTrue(false)` 跳过。不得改写为 PASS。
- 旧扫描：Mimosa deep scan 0 findings，但不是安全认证。

## 5. G0 判定

**PASS。** 所有基线可追溯，无未知修改。旧候选与正式 dist 均不得冒充本轮最终交付。

后续每个阶段在 `phase5-final-release-readiness` 分支单独提交。
