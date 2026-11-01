# Billing V2.0 第五阶段发行准备度审计

> 任务：`PHASE5-PLANNING-00`（只读）
> 基线：`488713a`；日期：2026-11-01
> 范围：Git/标签/发行包、Windows 交付、升级/回滚、版本/签名/安装、文档、测试与残余风险。
> 约束：未修改 dist、配置、代码、测试或标签；未读取真实账本。

---

## 1. 结论

### 1.1 第四阶段发行事实成立

- `billing-phase4-final` 是 annotated tag，peeled commit 为 `488713a`；工作区干净。
- 正式 `dist/Billing` 与候选 JAR 的 `a10e6148…` 一致；旧 dist 有独立备份。
- 既有最终回归为 93 套件 / 922 项 / 0 失败 / 0 错误 / 2 跳过。
- 隔离数据冒烟验证过登录、主界面、备份/恢复、F-4 迁移；未使用真实账本。

### 1.2 但“可以再发一个第五阶段正式版”还需要清理

当前**便携包能运行**，不等于**发行工程已就绪**：

1. 产品版本字符串仍是 `2.0.0-phase4-rc1`，EXE 元数据是 `2.0.0`，与“final”标签不是同一语义。
2. `Billing.exe` 未签名；无安装器、自动更新、卸载器、校验和/签名发布说明。
3. `dist/Billing/app` 含 JUnit/opentest4j/apiguardian 等测试依赖（发行包卫生问题）。
4. `README/PACKAGING/PROJECT_STATUS/CHANGELOG/ROADMAP/使用说明` 多处与当前事实不符。
5. 导入路径 P1 候选未定性；账户报表/专业报表未完成。
6. 手工桌面验收仍有残余；安全扫描仍为 partial/inconclusive。

**结论：** 第四阶段标签/成品包事实可保留；第五阶段若要出正式版，应先完成 P5-0 发行清理，再进入功能开发/最终发布。**不建议直接把当前包称为“专业报表版”或“2.0 最终版”。**

---

## 2. 发行基线证据

### 2.1 Git

| 项 | 值 |
| --- | --- |
| 分支 | `phase4-local-intelligence` |
| HEAD | `488713a66df6e619b7a96385ed75ebd6d4eab161` |
| 工作区 | clean |
| 最终 tag | `billing-phase4-final` |
| tag object | `d294e597499de67123e7a8beffee42ac9538b20a` |
| peeled | `488713a66df6e619b7a96385ed75ebd6d4eab161` |
| 旧 tag | `billing-phase4-complete` → `92f4f0d` |
| 格式检查 | `git show --check` 无诊断；`git diff --check` 无输出 |

tag message 记录了最终 HEAD、922 回归、F-3/F-4、T12 残余和 JAR SHA-256。它是目前最完整的发行事实载体；仓库内缺少独立的“发布说明/发行记录”Markdown。

### 2.2 产物

| 文件 | SHA-256 |
| --- | --- |
| `dist/Billing/app/billing.jar` | `a10e614836ff4271b35b1d8e220648135338aec61e7fd7024330bdc51edc8f3b` |
| `dist/Billing/Billing.exe` | `91278cf485faa282b419a3a6664b1fd1a237b4578129c6870ec88ea6ae27c053` |
| `dist/Billing/app/Billing.cfg` | `dc7923206e1fa33488ff1a50087c69df9a7329523a8eae1df5bc7d1a75beab2e` |

- 文件数 213：`app/` 41（39 JAR）、`runtime/` 151；`data/backup/config/export/logs` 保留。
- 体积 `du -sh` 为 99 MB（旧文档写 91 MB）。
- 候选 JAR 与正式 dist 相同（`a10e6148…`）。
- 旧 dist 备份：`dist/Billing.pre-final-20261101`；临时完整备份 214/214；旧 JAR `2045df44…`。
- 本审计没有读取/修改 data/backup 内容。

---

## 3. Windows 交付现状

### 3.1 形态

- `jpackage --type app-image`，不是 MSI/EXE 安装器；产物是便携文件夹。
- 自带 `runtime/`（jlink），目标机不需要 JDK；jlink 模块不含 `java.net.http`。
- 双击 `Billing.exe`；单实例文件锁；数据目录解析三级：`config/app.properties data.dir` → `<程序目录>/data` → `%LOCALAPPDATA%\Billing\data`。
- 程序目录不可写会显式提示并回退；云同步/网络盘/低磁盘空间有警告。
- 数据/备份/导出/日志/配置在同一个锚点目录，便于整目录迁移。
- 卸载 = 删除文件夹；无注册表/系统服务。

### 3.2 升级/回滚

- `Migrator`：版本高于程序则拒绝启动；非空库升级前自动 `PRE_MIGRATION` 备份；每版脚本独立事务；脚本 SHA-256 固定在代码中。
- Schema V2 已发布；V1→V2 迁移有测试。
- F-4：迁移后备份绝对路径不在新 backupDir 时，启动装配阶段按安全文件名/SHA-256 重定位；T16 失败注入通过。
- `RestoreService`：十步流程、失败回滚、残留检测；恢复后要求重启。
- `package.bat`：构建→jlink→jpackage；替换 dist 程序前把 data/backup/config/export/logs 移到 `dist/_keep`，完成后移回；**不备份旧程序目录**，jpackage 失败时可能留下半成品（数据仍在 `_keep`，但需要人工恢复）。
- 没有自动更新/回滚安装器；升级仍是“替换程序文件 + 保留 data”。

### 3.3 签名/安装

| 项 | 事实 |
| --- | --- |
| `Billing.exe` 数字签名 | **NotSigned**（`Get-AuthenticodeSignature`） |
| 安装器 | 无（app-image 便携目录） |
| 卸载器 | 无（删目录） |
| 自动更新 | 无 |
| SmartScreen/杀软 | 未签名包可能触发 SmartScreen/未知发布者提示；未做签名/声誉验证 |
| 校验和发布 | tag message 有 JAR 哈希；没有独立 `SHA256SUMS`/签名文件 |
| SBOM | 无 |

第五阶段若面向非技术家庭用户，建议至少决定：是否做代码签名、是否提供安装器/卸载器、是否发布校验和/签名说明。没有签名不阻止运行，但会降低交付可信度。

### 3.4 版本元数据

| 位置 | 值 |
| --- | --- |
| `pom.xml` | `2.0.0-phase4-rc1` |
| JAR Manifest / `billing-version.properties` | `2.0.0-phase4-rc1` |
| `Billing.cfg` | `jpackage.app-version=2.0.0` |
| EXE `FileVersion/ProductVersion` | `2.0.0` |
| Git tag | `billing-phase4-final` |

**问题：** 同一发行物的四个“版本”不完全一致。About/日志会显示 RC1；Windows 属性显示 2.0.0；标签说 final。第五阶段应统一版本来源（POM 单一来源），并在发布记录中明确“标签名/产品版本/Schema 版本”三者关系。

### 3.5 发行包卫生

`dist/Billing/app` 含：

```text
junit-jupiter-5.12.2.jar
junit-jupiter-api/engine/params-5.12.2.jar
junit-platform-commons/engine-1.12.2.jar
opentest4j-1.3.0.jar
apiguardian-api-1.1.2.jar
```

它们来自 `tools/package/package.bat` 的：

```bat
mvn -B -q dependency:copy-dependencies -DoutputDirectory=target\app
```

`copy-dependencies` 默认包含 test scope；`pom.xml` 的 JUnit 是 `scope=test`，仍被复制。结果是发行包多出测试框架/依赖，增加体积与安全面，且不是运行所需。

建议：显式 `-DincludeScope=runtime`，并在打包后断言 `app/` 不含 `junit/opentest/apiguardian`；重新核对 41 文件/39 JAR 的预期清单。

---

## 4. 文档与发布记录

### 4.1 已确认的漂移

| 文档 | 声称 | 实际 |
| --- | --- | --- |
| `README.md:72-75` | 13 表/29 索引/8 触发器/2 视图；schema v1；483 项测试；约 28,000 行；91 MB | 20 表/34 索引/8 触发器/2 视图；schema v2；922 项；41,695 行；99 MB |
| `docs/PACKAGING.md:96-103` | POI 5.2.5、Logback 1.5.8、schema v1、91 MB | POI 5.4.1、Logback 1.5.34、schema v2、99 MB |
| `docs/PROJECT_STATUS.md:25` | 第四阶段无正式标签，待确认 | `billing-phase4-final` 已存在 |
| `docs/CHANGELOG.md:22-23` | 封存标签待批准、dist 旧发布 | 标签/dist 已更新 |
| `docs/V2_FIVE_PHASE_ROADMAP.md:23` | 第四阶段 D/E/F 未开始 | 已完成并封存 |
| `docs/phase4/README.md:32` | 当前没有阶段四完成标签 | 不成立 |
| `docs/使用说明.md:220-233` | 账户卡有“本月变化”，详情六项 | 生产已清空/仅可见余额 |
| `docs/使用说明.md:310-315` | 账户报表期初+变化=期末 | 生产列占位 `—` |
| `docs/ACCEPTANCE_CRITERIA.md` / `TEST_PLAN.md` | 483/567/783 等历史数 | 当前 922；历史数只能作为历史 |

### 4.2 影响

- 用户会按手册找不存在的数据；新接手者会误判阶段状态、测试规模和 Schema。
- 发布说明缺失：没有独立文档记录“第五阶段前最终发行物/校验和/已知限制”。
- 历史验收记录不应改写；应新增“当前有效状态”并在 README/PACKAGING/PROJECT_STATUS 顶部标注“历史段落”。

### 4.3 建议

P5-0 文档任务（不改写历史结论）：

1. 新增/更新 `README` 当前事实段落（版本、Schema、测试、体积、导航数）。
2. 更新 `PACKAGING` 依赖版本、体积、Schema、测试依赖清理、签名/安装器状态。
3. 更新 `PROJECT_STATUS` 当前阶段/标签/测试/发行事实。
4. 更新 `CHANGELOG` 顶部“当前发布”条目（保留历史）。
5. 更新 `V2_FIVE_PHASE_ROADMAP` 阶段四状态。
6. 更新用户手册账户页/报表页，明确“当前可见余额/不可对账”语义。
7. 新增 `docs/phase5` 发布记录/残余风险索引；不要用历史验收数字冒充当前。

---

## 5. 测试与质量证据

### 5.1 已有

- 93 套件 / 922 项 / 0 失败 / 0 错误 / 2 跳过（既有最终记录 + 本地 Surefire XML；本轮未重跑）。
- 2 跳过：F-4 T12-A/T12-B 符号链接，Windows 无创建特权；**NOT TESTED，不是 PASS**。
- 关键覆盖：金额/余额、事务、权限 SQL、会话竞态、导出 actor、备份路径、F-4、智能授权/性能、UI 布局/主题/对比度。
- F-4 专项 24 项：22 PASS、T16 PASS、2 T12 NOT TESTED；125 项定向回归、93/922 全量、克隆 922 记录。

### 5.2 缺口

| 缺口 | 影响 |
| --- | --- |
| 报表 10 万笔性能/内存 | 无法证明专业报表可交付 |
| 报表聚合授权矩阵 | 可能泄露/漏算 |
| 生产授权 Dashboard KPI 等价 | 旧测试覆盖 legacy，不覆盖生产 |
| 导入 `resource_access`/可见性 | P1 候选未被发现 |
| 报表级导出/打印/PDF | 功能不存在 |
| 签名/安装器/升级自动化 | 发行依赖人工 |
| CI/远端构建 | 构建可复现性/供应链证据弱 |
| Mimosa 全量扫描 | 仍 partial/inconclusive；不能称安全通过 |

### 5.3 手工/桌面残余（继承）

阶段四文档记录且未被本轮重新验证的项目包括：

- 权限专项部分补验：家庭中心、智能中心五标签、导出、写入拒绝、成员停用、5 分钟/12 小时会话边界等；后续有局部桌面复验，但不等于全部人工验收。
- 原生 150% DPI/多尺寸全壳人工走查、危险操作/恢复/导入撤销/文件选择器等完整人工流程。
- T12-A/T12-B NOT TESTED。
- F-4 迁移首次启动 SHA 性能（备份多/大时可能变慢）。
- Mimosa partial/inconclusive；hook 通道 `scanner_enobufs` 遗留。
- 无反馈持久化、储蓄目标完成率未接入、Schema V3 未批准。

这些不是“本轮新发现”，但**必须作为第五阶段发布残余风险重新确认**；不能因为标签存在就视为全部通过。

---

## 6. 发行准备度矩阵

| 维度 | 状态 | 说明 |
| --- | --- | --- |
| Git 标签/提交 | ✅ | `billing-phase4-final` → `488713a` |
| 成品 JAR/EXE 哈希 | ✅ | 与候选一致 |
| 数据安全/迁移/回滚 | ✅（有残余） | Migrator/备份/恢复/F-4；T12 未测 |
| 便携运行/免 JDK/离线 | ✅ | jpackage app-image + jlink |
| 安装/卸载 | ⚠️ 无安装器 | 删目录即卸载 |
| 代码签名 | ❌ | EXE NotSigned |
| 自动更新 | ❌ | 无 |
| 版本一致性 | ❌/⚠️ | RC1 vs 2.0.0 vs final |
| 发行包卫生 | ⚠️ | 含测试依赖 |
| 文档一致性 | ❌ | README/PACKAGING/STATUS/CHANGELOG/手册滞后 |
| 测试基线 | ✅（有缺口） | 922；报表/导入/性能缺口 |
| 报表能力 | ❌/部分 | 专业报表未实现 |
| 导入权限 | ⚠️ P1 候选 | 未复现/未修复 |
| 安全扫描 | ⚠️ | partial/inconclusive |
| CI/可复现 | ❌/弱 | 本地 Maven/手工打包 |

**判定：**

- 作为“阶段四封存包”可以保留；
- 作为“第五阶段专业报表最终版”**尚未就绪**；
- 作为“可交付家庭用户的新版本”至少需要：版本统一、测试依赖清理、文档更新、导入 P1 定性、签名/安装器决策、报表功能与性能验收。

---

## 7. 发布前必须做出的决策

1. **产品版本**：继续 `2.0.0-phase4-rc1` 还是新版本 `2.1.0`？建议第五阶段使用 `2.1.0`，并把阶段四 RC1 作为历史。
2. **签名**：是否购买/使用代码签名证书？不签名是否接受 SmartScreen 提示？
3. **安装形态**：继续便携目录，还是提供安装器/卸载器？若提供，需 WiX/安装器方案与升级测试。
4. **PDF 依赖**：使用 JavaFX 打印/系统 Print to PDF，还是引入 PDF 库？需依赖/许可/安全审查。
5. **导入 P1**：是否作为独立热修复先于报表开发？若暂不修，是否接受风险并记录？
6. **报表范围**：A–G 哪些 Must/Should/Could；账户报表隐私语义；是否需要保存报表定义（可能触发 Schema V3）。
7. **文档**：谁负责更新 README/PACKAGING/STATUS/CHANGELOG/手册；历史记录如何标注。

---

## 8. 建议的发布流程（第五阶段）

1. 从干净 clone 构建；不在工作区直接打包。
2. `mvn -B clean verify`（全量）+ 报表/导入/性能专项；记录套件/用例/跳过。
3. 打包时 `includeScope=runtime`；断言 `app/` 无测试依赖；生成 SHA-256 清单。
4. 在隔离数据上冒烟：登录、报表、导出、打印、备份、恢复、导入、退出；不碰真实账本。
5. 版本统一：POM/JAR/EXE/About/文档；决定 `2.1.0`。
6. 签名/安装器（若批准）：签名、验证、SmartScreen 说明；卸载/升级测试。
7. 文档：当前状态/发行说明/残余风险/校验和。
8. 创建 final tag（仅用户授权）；保留旧 dist 与数据备份；不移动旧 tag。
9. 发布后不改写历史验收；新增证据索引。

---

## 9. 结论

第四阶段的“标签 + 发行包 + 测试基线”是真实存在的，不需要重做；但**发行工程与文档仍停留在阶段四收尾过程中**。第五阶段如果直接开始专业报表开发，会把“版本/签名/安装/文档/导入权限”债务带进最终交付。

建议：**先 P5-0 发行清理与决策，再 P5-1 报表数据层；最终发布前再做一次完整发行验收。**
