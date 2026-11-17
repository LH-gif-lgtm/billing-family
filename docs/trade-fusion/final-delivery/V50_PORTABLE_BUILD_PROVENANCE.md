# V5.0 Windows 便携构建来源与可重现性

- 日期：2026-11-17
- 候选：`BillingRC-2.1.0-portable.zip`
- 状态：**RC_PROVENANCE_VERIFIED / PORTABLE_ARCHIVE_BUILT / ZIP 两次独立构建字节一致**
- V5.1 更新：因修正包内 `USER_GUIDE.md`（旧版与实际 GUI 不一致）重建候选；
  新 ZIP `e32d7e87…` 取代旧 `21386f6b…`，旧候选归档于 `build/archive/r12-*-v50-final/`。

## 1. 候选身份

| 属性 | 值 |
|---|---|
| sourceCommit | `51af6580a05666cca8cca2c146a513799350cfe8`（指南修正提交） |
| 正式源码等价点 | `1f3ffa89d549b04f3f8cb9347d4e93ed2206f220`（`git diff` src/main+pom = 0） |
| sourceBranch | `feature/trade-fusion-p4-r1-closure` |
| 正式源码差异 | `formalSourceDiff=UNCHANGED`（相对构建时提交） |
| 工作区（src/main、pom.xml） | CLEAN |
| 应用 JAR SHA-256 | `92e3a83154c2f08e1b3053309eb30742ce4ba6d58df74c03b4b42336f0a1cd6e`（未变） |
| ZIP SHA-256 | `e32d7e8795160f151ee358097fb48fb447edfebbec608fe7d0a82de477383c0e` |
| ZIP 字节数 | 75 607 560 |
| ZIP 条目数 | 201（含 `BillingRC\app\billing.jar`、`runtime`、`USER_GUIDE.md`、`THIRD_PARTY_NOTICES.md`） |
| Java 运行时 | Eclipse Temurin **21.0.13+9**（`build/temurin/temurin-21/jdk-21.0.13+9`） |
| jpackage | 21.0.13 |
| Maven | 3.9.9（离线 `-o`） |
| JavaFX | 21.0.12（JAR 依赖随包） |
| SQLite 驱动 | `sqlite-jdbc` 随包（哈希清单核对） |
| Schema | v17 |
| 构建脚本 | `tools/release/Build-RcCandidate.ps1` + `Build-RcPortable.ps1` |
| 构建参数 | `-SkipTests`（测试在独立回归中执行）；`MAVEN_ARGS=-o` |

## 2. 可重现性（两次独立构建）

| 构建 | app-image | JAR SHA-256 | ZIP SHA-256 | 结果 |
|---|---|---|---|---|
| #1 | 重新 jpackage | `92e3a831…` | `e32d7e87…` | 保留于 `build/v51-repro-1/` |
| #2 | 重新 jpackage | `92e3a831…` | `e32d7e87…` | `build/r12-portable-2/` |

- `cmp` 结果：**ZIP_IDENTICAL**（逐字节一致）；
- 归档时间戳由构建脚本统一为固定时刻（2026-01-01T00:00:00Z）；
- 两次构建均从同一 HEAD、同一 Temurin、同一离线依赖完成；未通过忽略文件或改断言实现。

## 3. 来源核对（`Verify-RcProvenance.ps1`）

```
sourceCommit=51af6580…
repoHead=51af6580…（构建时）
formalSourceDiff=UNCHANGED
appJarSha256=92e3a831…
inputJarHashMatch=PASS
launcherClass=PASS
bundledRuntime=PASS
dependency[javafx-base/graphics/controls/sqlite-jdbc]=PASS
hashEntriesChecked=233
hashEntriesFailed=0
result=RC_PROVENANCE_VERIFIED
```

## 4. 运行时许可与 NOTICE

- Temurin 21.0.13+9：GPLv2 + Classpath Exception；包内 `runtime/release` 记录 JAVA_VERSION。
- `THIRD_PARTY_NOTICES.md` 已打入 ZIP 根；许可证审计见 `V50_LICENSE_ASSET_AUDIT.md`。
- 未使用 Oracle JDK 运行时；未把旧 ZIP 哈希与新源码拼接（本次 ZIP 从当前 HEAD 重建）。

## 5. 与正式载荷的关系

- 本 ZIP 为 **隔离候选/正式应用构建产物**（`src/main` 正式代码），不含 dev-only 25 数据集/智能库存界面（仍需 B1/C 审批接入）。
- 25 数据集/决策中心在隔离候选 `ISOLATED_INTEGRATION_CANDIDATE` 中验收，不进入本 ZIP 的用户入口。
- 真实家庭账本未参与任何构建或验收。

## 6. 证据文件

- `build/r12-rc/MANIFEST.txt`、`SHA256SUMS.txt`、`RC_PROVENANCE.txt`
- `build/r12-portable/PORTABLE_STATUS.txt`
- `build/v51-repro-1/`（构建 #1 的 ZIP/MANIFEST）
- `build/r12-portable-2/`（构建 #2）
- `build/v51-candidate-build-1.log`、`build/v51-portable-build-1.log`、`build/v51-portable-build-2.log`、`build/v51-provenance.log`
- 便携验收/中文路径：`build/v51-portable-accept.log`、`build/v51-unicode.log`
- ZIP 载荷启动冒烟：`build/v51-zip-smoke-new.log`（exit 0，schema v17，主窗口显示，干净关闭）
