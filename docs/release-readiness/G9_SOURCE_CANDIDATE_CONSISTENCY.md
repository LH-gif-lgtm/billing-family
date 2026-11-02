# G9 — 源码、Git、候选包一致性审计

日期：2026-11-02
结论：**首次检查 FAIL（旧候选缺 24 个运行时 JAR）；重建后 PASS。**

> 后续 G10/G11 代码变更使 `795116b` 候选过期；G16 已从 `5a05bc2` 重建最终候选并重复同一套 JAR/依赖一致性检查。
> 最终结论以 `G16_FINAL_REGRESSION_CANDIDATE.md` 和 `evidence/g16` 为准。

## 1. 提交关系

- 分支：`phase5-final-release-readiness`
- HEAD：`795116b`
- 代码/构建提交：`0ae7ef2`
- 区间 `0ae7ef2..795116b` 只有 1 个提交：

```
795116b docs(release): publish final readiness report and risk register
```

实际文件差异（`git diff --name-status`）：

```
A docs/release-readiness/EXECUTION_LOG.md
A docs/release-readiness/FINAL_RELEASE_READINESS_REPORT.md
A docs/release-readiness/FINAL_RISK_REGISTER.md
A docs/release-readiness/GUI_FINAL_ACCEPTANCE_MATRIX.md
A docs/release-readiness/RELEASE_ARTIFACT_MANIFEST.md
M docs/release-readiness/WINDOWS_CLEAN_ENVIRONMENT_REPORT.md
A docs/release-readiness/evidence/g5/g5-01-no-jdk-chinese-space-path.png
A docs/release-readiness/evidence/g7-restore-smoke.txt
```

问题回答：

1. 只有文档变化？**是**。
2. 修改 Java 源码？**否**（`git diff --name-only ... -- '*.java'` 为空）。
3. 修改 FXML？**否**。
4. 修改 CSS？**否**。
5. 修改图片/资源？仅新增验收截图，不进入 JAR。
6. 修改 Maven 配置？**否**。
7. 修改打包脚本？**否**。
8. 修改运行时配置？**否**。
9. 影响版本号？**否**，仍为 2.1.0。
10. 影响候选包内容？**不应影响**；JAR 哈希保持 `684715fc…af7e`。

## 2. 旧候选失效

`%TEMP%\Billing-2.1.0-Final-Readiness-0ae7ef2\Billing`：

- `app/` 仅剩 8 个文件（billing.jar + 7 个依赖），应有 31 个运行时 JAR；
- `sha256sum -c SHA256SUMS.txt`：24 个文件 `FAILED open or read`；
- 目录修改时间 21:57:19，发生在构建之后；
- 原始截图/CLI 通过结果不能继续代表这个损坏目录。

证据：

- `evidence/g9/candidate-sha-check-failed.txt`
- `evidence/g9/candidate-app-files-after-corruption.txt`

**处置：旧候选作废，不用于 G10–G17。**

## 3. 重建候选

新路径：

```
%TEMP%\Billing-2.1.0-Final-Readiness-795116b\Billing
```

构建后立即检查：

- `app/*.jar`：31 个；
- `app/` 总文件：32（31 JAR + Billing.cfg + .jpackage.xml 中的计数以目录为准）；
- 运行时依赖名称与 `target/app` 31 个完全一致；
- 依赖 SHA-256 与 `target/app` 完全一致（0 missing / 0 extra / 0 hash diff）。

## 4. JAR 内容差异

候选 JAR 与独立克隆 `0ae7ef2` 的 `target/billing.jar`：

| 项 | 数量 |
| --- | --- |
| 条目 | 567 vs 567 |
| 缺失/多余 | 0 / 0 |
| 二进制差异 | 0 |
| 文本内容差异 | 0 |
| 仅换行差异（CRLF/LF） | 13 |
| 二进制/文本完全相同 | 540 / 14 |

仅换行差异的文件：`META-INF/maven/.../pom.xml`、`billing-version.properties`、`css/*.css`、部分 FXML。机器可读报告：`evidence/g9/jar-content-diff.json`。

结论：**没有编译产物差异，没有资源内容差异；只有 Git 工作区换行差异。**

## 5. 候选哈希

| 文件 | SHA-256 |
| --- | --- |
| `app/billing.jar` | `684715fc960efe26c389b405676b12c10eacbb27207ec08a318612946200af7e` |
| `Billing.exe` | `0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91` |
| `app/Billing.cfg` | `b8e92744866521f27801db0c50d1c657c672b9f422bfa94cfb34b12cac973c36` |
| `SHA256SUMS.txt` | 186 条，全部 OK |

Manifest：`Main-Class: com.billing.Launcher`，`Implementation-Version: 2.1.0`。版本资源 `2.1.0`。

## 6. 功能冒烟

在新候选副本上：

- `BillingCli check --full`：PASS（20 表 / 34 索引 / 8 触发器 / 2 视图，结构指纹一致）；
- `BillingCli stats`：4 账户 / 66 分类 / 3 成员 / 145 账单 / 1 作废；
- `legacy-access-repair diagnose`：0 缺口（Phase4 兼容账本）。

## 7. G9 判定

- 源码变化：无。
- 候选旧包：**失效**，已作废。
- 重建后候选：**PASS**。
- 资源/依赖/编译产物：可追溯，无未解释差异。

**G9 = PASS（重建后）。** 后续 G10–G17 必须使用新候选 `795116b`，不得再使用旧 `0ae7ef2` 目录。
