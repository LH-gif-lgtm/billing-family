# PHASE5 FINAL QUALITY EXECUTION LOG

> 日期：2026-11-02
> 任务：PHASE5-FINAL-QUALITY-GATE-01
> 代码 HEAD：`19a023a`

## F0 基线（09:10–09:20）

- Git：分支 `phase5-professional-reports`，起始 HEAD `bca80f3`，工作区 clean；
- `03942d0..bca80f3` 仅文档/截图变化，旧候选仍对应生产代码；
- Phase 4 标签 `billing-phase4-final` 未变；
- 旧候选 187 文件、无测试依赖、SHA 全对；
- UIA 探测：JavaFX 控件可访问；模态 `VoidReasonDialog` UIA 子节点为 0；
- Microsoft Print to PDF 可用；pypdf 6.14.2。

产物：`PHASE5_FINAL_QUALITY_BASELINE.md`、`f0-login-window.png`。

## F1 真实 GUI（09:20–09:30）

真实候选（修复版 Fixed4）实测：

- 管理员登录、首页、自动备份提示；
- 新增收入 500（工资/家庭银行卡）；
- 新增支出 150.50（买菜/家庭现金）；
- 编辑种子账单 99 → 199；
- 详情对话框；
- 作废 → 撤销作废（作废原因对话框，DB 状态二次确认）；
- 状态筛选「全部（含作废）」；
- 关键词搜索「F1 GUI午餐」→ 1 行；
- 报表总览/分类/成员/结构/账户/预算/年度；
- 上一期/回到本期；
- CSV 5,623 bytes、XLSX 12,445 bytes（8 Sheet）；
- 打印预览 6 页；
- 访客打开数据安全页，显示仅管理员可查看。

产物：`f1-*.png`、`f3-guest-security.png`、`PHASE5_FINAL_GUI_33_STEP_ACCEPTANCE.md`。

## F2 PDF（09:28–09:34）

- 多页系统 PDF：6 页 A4，每页页眉/页脚/页码，跨页续页表头；170,505 bytes；SHA `6f9930…`；
- 单页：空账本仍 5 页；正常账本 6 页；只打印第 1 个节点页脚为 `1/6`，不能当单页；
- 单页结论 BLOCKED，保留诊断 PDF `Billing-F2-DIAGNOSTIC-subset-page1-of-6.pdf`。

产物：`PHASE5_PDF_FINAL_ACCEPTANCE.md`、两份 PDF。

## F3 失败/无权限视觉（09:34–09:37）

- 访客数据安全页：真实 `NO_PERMISSION` 文案 + 空备份表；
- 访客设置页、记一笔页；
- 会话过期：登录 5 分钟后保存 12.34 仍成功，未出现 PIN 对话框，未标记 PASS；
- 数据库只读/查询失败/导出失败/备份失败/恢复损坏/访客写拒绝：未注入，NOT TESTED。

产物：`PHASE5_FAILURE_VISUAL_ACCEPTANCE.md`、`f3-*.png`。

## F4 Controller 审查（09:37–09:40）

- `ReportCenterController` 1,233 行、136 `@FXML`、2 任务/2 ticket/9 状态；
- 不做大规模重写；
- 新增/保留快速切换、取消、重试测试；
- 本轮真实缺陷不在报表控制器，而在编辑/列表/搜索。

产物：`PHASE5_REPORT_CONTROLLER_REVIEW.md`。

## F5 性能（09:49–09:51）

- 1K seed 103ms，summary 中位数 0ms，峰值堆 37MB；
- 10K seed 573ms，summary 6ms，峰值堆 167MB；
- 100K seed 12,705ms，summary 152ms，结构 895ms，账户 822ms，年度 1,443ms；
- 100K 峰值堆 563MB，GC 21 次/278ms，GC 后 8MB；
- SQL 计数/FX 帧时间未测。

产物：`PHASE5_FINAL_PERFORMANCE_ACCEPTANCE.md`、`f5-performance-final.log`。

## F6 回归/克隆/候选（09:38–09:48）

- `mvn -B clean verify`：957 / 0 / 0 / 2，105 XML，BUILD SUCCESS；
- 独立克隆 `19a023a`：957 / 0 / 0 / 2，BUILD SUCCESS；
- 最终候选：187 文件 / 186 SHA / 94MB / 31 app JAR / 无测试依赖；
- JAR `4b23cf54…`，EXE `0bb30c47…`，CFG `b8e92744…`；
- SHA 全对；CLI initdb/check --full EXIT 0；真实登录窗口；error.log 0。

产物：`PHASE5_FINAL_REGRESSION_REPORT.md`、`PHASE5_FINAL_RELEASE_CANDIDATE_REPORT.md`、`f6-final-candidate-login.png`。

## 本轮修复（5 项）

1. 编辑账单二次验证预检；
2. 收支切换后快捷分类刷新；
3. 新增账户可见范围选择 + 创建前预检；
4. 作废/撤销作废按钮绑定；
5. 关键词搜索 NULL remark 错误匹配。

新增回归测试 5 个，总测试数 952 → **957**。

## 未完成

- 单页 PDF（产品能力缺口）；
- F3 多数故障注入；
- SQL 计数/FX 帧时间；
- 手动备份/恢复、成员切换、授权撤销 GUI 点击；
- T12 符号链接；
- Mimosa 最终 diff 深度扫描 0 findings；扫描运行时仍 inconclusive/partial；
- 正式 dist/tag/push。
