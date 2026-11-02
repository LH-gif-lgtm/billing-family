# PHASE 5 最终产品验收（F1–F7 冲刺）

> **历史记录：** 本文记录 2026-11-01 的 B 级验收；2026-11-02 的 PHASE5-FINAL-QUALITY-GATE-01 已发现并修复 5 个真实缺陷，最终结论与候选以 `PHASE5_FINAL_QUALITY_GATE_REPORT.md` 为准。本文保留，不覆盖历史证据。

> 日期：2026-11-01
> 分支：`phase5-professional-reports`
> 最终源码/候选构建 HEAD：`03942d08085f79fa930609f5314c7d777d2a6c8e`
> 最终候选：`%TEMP%\Billing-2.1.0-Final-Candidate\Billing`
> 版本：2.1.0；Schema V2（20 表 / 34 索引 / 8 触发器 / 2 视图）
> **结论：B — 有条件通过，存在已知残余；不能宣布 A，也没有 C 级阻断。**

---

## 1. 最终源码与候选

| 项 | 值 |
| --- | --- |
| 源码 HEAD | `03942d0` |
| 候选构建 HEAD | `03942d0` |
| 候选路径 | `%TEMP%\Billing-2.1.0-Final-Candidate\Billing` |
| 文件 | 187（186 项 SHA256SUMS） |
| 运行 JAR | 32（billing.jar + 31 依赖） |
| 体积 | 94 MB |
| 测试依赖 | 0 |
| EXE SHA-256 | `0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91` |
| JAR SHA-256 | `96cfd3f3662374bd86856ae36ee384d285666a89e0729edee58ea9bf35836117` |
| CFG SHA-256 | `b8e92744866521f27801db0c50d1c657c672b9f422bfa94cfb34b12cac973c36` |
| 签名 | NotSigned（未伪造） |
| SHA 校验 | `sha256sum -c` 全部 OK |
| 正式 dist / Phase 5 tag / push | 未执行 |

最终候选冒烟：

- `Billing.exe` 真实窗口标题 `家庭成员登录`；
- `logs/error.log` 0 字节；
- 正常关闭；
- CLI `check --full`：20/34/8/2、结构指纹一致、EXIT 0。

---

## 2. F1：33 项 GUI 验收矩阵

执行方式区分：

- **GUI**：真实候选 JavaFX 窗口/控件（UIA 或场景控件触发），不是 Service 代替；
- **Service**：H6 候选 JAR 业务链，仅证明业务逻辑，不冒充 GUI；
- **PARTIAL**：有真实证据，但未完成用户级点击/状态；
- **NOT TESTED**：未执行，不写成 PASS。

| # | 步骤 | 执行方式 | 结果 | 状态 |
| ---: | --- | --- | --- | --- |
| 1 | 启动 Billing.exe | 候选 EXE 真实启动 | 登录窗口 `家庭成员登录` | PASS |
| 2 | 首次初始化 | 候选 `initdb`/首次启动日志 | schema v2、模板数据建立；未完成 UI 首次设 PIN | PARTIAL |
| 3 | 创建合成管理员 | H6 Service + 候选登录页显示管理员 | 管理员身份存在 | PARTIAL |
| 4 | 管理员登录 | GUI：成员选择、PIN、安全登录 | 进入 `家庭账本 — Billing` | PASS |
| 5 | 打开首页 | GUI：登录后主壳 | 主壳/导航加载 | PASS |
| 6 | 新建家庭账户 | H6 Service；UI 账户对话框已打开但未完成家庭可见性切换 | 账户存在 | PARTIAL |
| 7 | 新建私人账户 | H6 Service | 账户存在 | PARTIAL |
| 8 | 新建普通成员 | H6 Service | 成员/身份存在 | PARTIAL |
| 9 | 新增收入 | H6 Service | 收入 12,000 | PARTIAL |
| 10 | 新增支出 | H6 Service | 支出 99 | PARTIAL |
| 11 | 编辑账单 | H6 Service | 金额从 88 改为 99 | PARTIAL |
| 12 | 作废账单 | H6 Service | 作废并撤销作废 | PARTIAL |
| 13 | 查询与筛选 | Service/测试，未做本次 GUI 筛选点击 | 查询逻辑既有测试通过 | PARTIAL |
| 14 | 切换家庭成员 | H6 Service 登录切换；GUI 切换按钮未实走 | 成员会话可切换 | PARTIAL |
| 15 | 私人账单不可见 | H6 Service + 安全测试 | 管理员默认不可见 | PASS（Service） |
| 16 | 家庭账单可见 | H6 Service + 安全测试 | 家庭数据可见 | PASS（Service） |
| 17 | 打开财务报表中心 | GUI：点击财务分析 | 报表页真实显示 | PASS |
| 18 | 月度报表 | GUI：总览页 | 收入/支出/结余/储蓄率 | PASS |
| 19 | 分类报表 | H5 真实 Stage 页签截图；未做本次 GUI 点击 | 图表/分类表 | PARTIAL |
| 20 | 成员报表 | H5 真实 Stage 页签截图 | 成员表 | PARTIAL |
| 21 | 账户资金流 | H5 真实 Stage 页签截图 | 账户表/对账范围 | PARTIAL |
| 22 | 预算报表 | H5 真实 Stage 页签截图 | 预算表/偏差 | PARTIAL |
| 23 | 年度报表 | H5 真实 Stage 页签截图 | 12 月/年度结构 | PARTIAL |
| 24 | 更换统计期间 | `FxmlLoadTest` 真实控件触发 | 上月/自定义逻辑 | PASS（UI 自动化） |
| 25 | 更换比较期 | `FxmlLoadTest` 真实控件触发 | 比较关闭/重载 | PASS（UI 自动化） |
| 26 | CSV 导出 | GUI 点击导出 CSV | 文件 5,455 bytes，BOM，金额 12000/2099/9901 | PASS |
| 27 | XLSX 导出 | GUI 点击导出 Excel | 12,111 bytes，8 个 Sheet（含账单明细） | PASS |
| 28 | 导出内容与屏幕合计 | CSV/XLSX 读取 | 收入 12000、支出 2099、结余 9901，与屏幕一致 | PASS |
| 29 | 打印预览 | GUI 点击打印，真实预览窗口 | 6 页预览、`第 1 / 6 页`、可取消 | PASS |
| 30 | 手动创建备份 | H6 Service；GUI“立即备份”UIA 调用超时 | 备份真实生成/校验 | PARTIAL |
| 31 | 新增后恢复备份 | H6 Service | 恢复后账单数回退 | PASS（Service） |
| 32 | 重启程序 | H6 恢复后重开 + 最终候选启动/关闭 | schema v2、数据可打开 | PASS（非 GUI 点击） |
| 33 | 恢复后账单/余额/权限 | H6 Service + CLI check | 账单数/权限验证通过 | PASS（Service） |

**F1 结论：PARTIAL。** 真实 GUI 完成了登录、报表总览、CSV/XLSX、打印预览与取消；数据录入、编辑/作废、成员切换、备份/恢复仍主要依赖候选 JAR 业务链，不能写成“33 步 GUI 全部 PASS”。

复现：
- F1 GUI 证据：`docs/screenshots/phase5-final-hardening/f1-report-overview-1440x900.png`
- GUI 打印预览：`docs/screenshots/phase5-final-hardening/f1-print-preview-1440x900.png`
- H6 业务链：`PHASE5_CANDIDATE_BUSINESS_ACCEPTANCE.md` 33/33。

---

## 3. F2：真实 Windows PDF

| 项 | 结果 |
| --- | --- |
| 驱动 | Microsoft Print to PDF |
| 输出 | `docs/phase5/artifacts/Billing-F2-multi-6pages.pdf` |
| 页数 | 6 |
| 页面 | A4 595.32 × 841.92 pt |
| 每页页眉 | `Billing 专业财务报表` + 范围/比较期 |
| 每页页脚 | `第 X / 6 页 · 生成 ... · 仅包含当前身份可见数据` |
| 跨页 | 账户/时间/月内日/年度表出现“（续）”并重复表头 |
| 中文/金额 | 文本可提取：收入、支出、固定支出、¥12,000.00、¥2,099.00、¥9,901.00 |
| 单页 | `Billing-F2-page1-a4.pdf`（同一系统打印作业第 1 页） |
| SHA | 多页 `00051880…`；单页 `bb1eced4…` |

发现并修复：第一版多页 PDF **第 1 页页脚被挤出**。原因是只按行数分页，没有计算表格块标题/表头高度；现已限制每页 18 行 + 7 个表格块，重新生成的 6 页每页均有页脚。

**F2 结论：PASS（多页系统 PDF）；单页验证来自同一作业第 1 页，不是单独第二次单页打印。**

---

## 4. F3：异常/失败/无权限 UI

已覆盖：

- 空账本：`phase5-report-empty-light-1280x800-*.png`；
- 未登录：`phase5-report-logged-out-light-1280x800-tab0.png`；
- 打印预览打开/取消：`f1-print-preview-1440x900.png`；
- 报表快速切换/取消/重试：`FxmlLoadTest.reportTabSwitchingAndCancelAreCoherent` PASS；
- 登录失败/会话失效：既有安全测试，不是本次截图。

未覆盖：

- 真实 `NO_PERMISSION` 报表截图；
- 查询失败（数据库异常）截图；
- 导出失败、备份失败模拟截图；
- 这些状态没有伪造截图。

**F3 结论：PARTIAL。**

---

## 5. F4：报表 Controller 复杂度审查

- `ReportCenterController`：1233 行；136 个 `@FXML` 字段；2 个任务引用、2 个 ticket、9 个结果/状态字段、`loadedTabs` 集合。
- 未发现可以安全抽取且不改变行为的最小重复逻辑；本轮**不重写 Controller**，避免引入新竞态。
- 新增 UI 测试：快速切换 6 个页签、取消、重试，最终年度表 12 行、不显示失败、取消状态正确、重试恢复首屏。
- 既有缓存测试：相同键命中、数据版本失效、成员/成员×分类不串结果。
- 结论：**ACCEPTED RESIDUAL（结构复杂但本轮无证据支持重构）**；后续若继续加页签，应先抽离任务协调器。

---

## 6. F5：运行质量

2026-11-01 第二轮 1K/10K/100K：

| 数据量 | 冷 summary | summary 中位数 | 峰值堆 | GC | GC 时间 |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 1K | 12ms | 0ms | 55MB | 1 | 1ms |
| 10K | 8ms | 7ms | 167MB | 4 | 11ms |
| 100K | 167ms | 167ms | 559MB | 21 | 285ms |

- 100K summary 仍 <500ms；
- structural 991ms、accounts 823ms、annual 1,474ms（100K，负载较高轮次）；
- 峰值堆 559MB，GC 后 8MB；未观察到持续增长；
- 未接入运行期 SQL 计数；未逐帧测量 FX 线程；未做 100K UI 长时交互。

**F5 结论：PARTIAL（墙钟/CPU/GC/峰值堆有证据；SQL 计数/FX 帧时间缺失）。**

---

## 7. F6：固定/弹性/未识别口径

保留保守定义：

- 固定支出只认已确认固定账单期次的 `confirmed_txn_id`；
- 其余计入统计支出归入“弹性/非固定”；
- 没有独立“未识别金额”桶；
- 固定 + 弹性 = 可见支出总额；**非固定不等于系统认定它是弹性消费，只表示没有固定账单证据**。

测试新增断言：

```text
structure.totalExpense == structure.fixedExpense + structure.variableExpense
```

`ReportStructuralTest` 通过：总支出 3800 = 固定 3100 + 弹性 700。

**F6 结论：PASS（口径明确，无伪造未识别桶）。**

---

## 8. F7：全量回归/克隆/安全

| 项 | 结果 |
| --- | --- |
| 当前工作区 `mvn -B clean verify` | **952 / 0 / 0 / 2**，BUILD SUCCESS |
| Surefire XML | 105 个 |
| 独立克隆 `03942d0` | **952 / 0 / 0 / 2**，BUILD SUCCESS |
| 安全包 | 109 用例通过（H7 基线） |
| T12-A/T12-B | SKIPPED / NOT TESTED（Windows 符号链接权限） |
| Mimosa | partial / inconclusive，未声明安全认证通过 |
| Schema | V2，未变更 |
| Git | 本轮代码/测试/证据提交后检查 |

---

## 9. 已发现/已修复

1. **打印页脚丢失**：多页打印第 1 页内容超出页面；已按表格块高度分页，系统 PDF 6 页全部有页脚。P1 打印缺陷，已修复。
2. **报表结构说明**：明确“非固定”不等于“已认定弹性”，避免把未识别手工支出直接说成弹性消费。已改模型 Javadoc/UI 说明与测试。
3. **H5 150% 裁切/空态 0/未登录空卡**：已在 H5 阶段修复。
4. **Controller 复杂度**：发现 1233 行/136 注入点，但本轮不改结构，补快速切换/取消测试。

## 10. 未解决残余与发行影响

| 残余 | 影响 | 阻断发行？ |
| --- | --- | --- |
| F1 33 步中数据录入/编辑/备份恢复仍以 Service 为主 | 用户级点击链未完全证明 | 阻断 A；不阻断 B 候选评审 |
| 单页 PDF 未单独第二次打印 | 单页验证来自多页第 1 页 | 阻断 A；多页/单页版式有证据 |
| F3 NO_PERMISSION/失败截图缺失 | 异常视觉态不完整 | 阻断 A |
| 账户页新建账户固定为 PRIVATE | 创建家庭账户需再到家庭中心改可见性，用户路径不够直接 | 阻断 A（UX），不阻断 B |
| 100K 峰值堆 559MB | 大账本内存压力 | 需继续观察，不阻断 B |
| SQL 计数/FX 帧时间未测 | 性能证据不完整 | 阻断 A |
| T12 NOT TESTED | 符号链接环境限制 | 阻断 A |
| Mimosa partial | 不能声明安全认证 | 阻断 A |
| 正式 dist/tag/push 未授权 | 未正式发布 | 发行需用户批准 |

## 11. 结论

**B：有条件通过。**

- 产品核心报表/导出/打印/权限/备份恢复/性能证据均存在；
- 真实 PDF 已生成并通过页数、A4、页眉、页脚、跨页表头、中文/金额检查；
- 但 F1 仍未完成 33 步真实 GUI 点击，F3 失败态与 PDF 单页独立打印仍有缺口；
- 不能写成 A；没有 P0/P1 数据破坏或权限泄露证据，不能写成 C。

正式替换 `dist/Billing`、创建 `billing-phase5-final`、push 仍需用户明确批准。
