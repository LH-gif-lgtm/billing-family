# Billing V2.0 阶段三 E 第三批验收报告

验收日期：2026-10-18

分支：`phase3-ui-upgrade`

起始检查点：`724fa9b6584543340713cabe6572841182803df6`

实现检查点：`65828d9c388e63dc4d2f7817d58158da43e88fb9`

## 1. 范围与结论

本批仅升级预算管理、储蓄目标、固定账单三个 PC 桌面端页面。未进入阶段三 E 第四批，也未开发阶段四智能分析、移动端、局域网服务、远程 API 或多设备同步。

技术验收结论：通过。三个页面已统一到现有暖系治愈风设计系统，真实 JavaFX 截图无渲染异常，完整 Maven 回归 604 项全部通过。视觉验收仍需用户查看本报告所列截图后确认。

## 2. 开发前审计

- Git 分支和 HEAD 与任务书一致，工作区在开发前干净。
- 开发前执行 `mvn -B clean verify`：600 项通过，失败 0，错误 0，跳过 0。
- 预算原有能力：按月切换、新增、编辑、启停、复制上期、删除；使用金额继续由统一授权查询链计算，风险级别继续使用预算中已保存的提醒阈值。
- 储蓄目标原有 Service 只支持查询和创建，没有编辑、修改进度、完成或停用接口。本批没有虚构这些能力，也没有新增字段或资金流水。
- 固定账单原有能力：新增、编辑、暂停、恢复、结束、删除、生成到期草稿、确认、调整金额/日期后确认、跳过、过期处理；防重复确认和权限验证保持不变。
- 未修改 Repository、Service、SQLite Schema、迁移文件或财务算法。

## 3. 实际完成内容

### 3.1 预算管理

- 新增当前预算、已使用、剩余预算、风险状态四张概览卡。
- 汇总优先使用总预算；没有总预算时才汇总启用的分类预算，避免总预算与分类预算重复计算。
- 使用进度改为进度条、百分比和文字风险状态共同表达，阈值完全沿用现有业务数据。
- 改善月份切换、表格层级、操作区、空状态及滚动布局。
- 访客态保留有权查看的数据，同时禁用新增、编辑、启停、复制和删除操作。
- 1280 宽度及 150% 大字号下，金额与关键日期完整显示。

### 3.2 储蓄目标

- 在现有家庭中心“预算与储蓄目标”页内升级，不新建业务体系。
- 以目标卡片展示名称、状态、目标金额、已记录进度、百分比、可见性和目标日期。
- 新增当前可见目标数、目标金额合计、记录进度合计概览。
- 明确提示“目标记录不代表真实转账或冻结资金”，避免误导。
- 汇总只基于当前身份经过 Service 授权后返回的目标；访客只读态禁用新增预算和新增目标。

### 3.3 固定账单

- 新增当前可见规则、生效中、待确认、最近到期四张概览卡。
- 固定规则与待确认草稿分 Tab 展示，重整表格、操作栏和空状态。
- 选择待确认记录后展示核对提示；直接入账前增加金额、日期、账户、分类及影响说明的确认步骤。
- 调整金额/日期后确认、跳过、暂停、恢复、结束、删除等原能力完整保留。
- 生成草稿不自动入账，确认成功后立即刷新；Service 继续负责重复确认和权限拒绝。

## 4. 复用内容

- 复用 `base.css` 的主题 Token、圆角、边框、阴影、按钮、表格和大字号机制。
- 复用现有家庭品牌小屋透明 PNG；未生成新插画。
- 复用现有 `EmptyState`、统一错误出口、Toast、危险操作确认、身份会话和授权 Service。

## 5. 截图验收

截图目录：`docs/screenshots/phase3-e-batch3/`。全部来自真实 JavaFX Stage、临时 SQLite 账本和合成数据；`_failures.txt` 记录“无渲染异常”。共 25 张 PNG。

重点截图：

- 预算：`batch3-budget-light-1280x800.png`、`batch3-budget-light-1440x900.png`、`batch3-budget-light-1586x992.png`、`batch3-budget-dark-1586x992.png`、`batch3-budget-large-1280x960.png`
- 储蓄目标：`batch3-savings-light-1280x800.png`、`batch3-savings-light-1440x900.png`、`batch3-savings-light-1586x992.png`、`batch3-savings-dark-1586x992.png`、`batch3-savings-large-1280x960.png`
- 固定账单：`batch3-recurring-light-1280x800.png`、`batch3-recurring-light-1440x900.png`、`batch3-recurring-light-1586x992.png`、`batch3-recurring-dark-1586x992.png`、`batch3-recurring-large-1280x960.png`
- 空状态：`batch3-budget-empty-1280x800.png`、`batch3-savings-empty-1280x800.png`、`batch3-recurring-empty-1280x800.png`
- 权限态：`batch3-budget-guest-read-only-1280x800.png`、`batch3-savings-guest-read-only-1280x800.png`
- 弹窗：`batch3-budget-create-dialog.png`、`batch3-savings-create-dialog.png`、`batch3-recurring-create-dialog.png`、`batch3-recurring-confirm-dialog.png`
- 待确认：`batch3-recurring-pending-light-1440x900.png`

## 6. 测试结果

专项回归：

- `PlanningPagesUiTest`：4 项通过，覆盖三页数据结构、选择保护、储蓄目标非转账提示，以及 1280×800、1440×900、1586×992、深色和 150% 大字号布局。
- 包含架构、预算与固定账单、FXML 加载、家庭协作、主题和样式的专项组合回归均通过。
- 截图工具真实启动 JavaFX，25 张 PNG 生成成功，渲染失败 0。

最终完整回归：

```text
mvn -B clean verify
Tests run: 604, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

权限与业务安全覆盖继续包含家庭/个人数据隔离、授权口径、固定账单确认归属、防重复确认、金额边界、备份恢复和数据库兼容。完整回归比开发前基线新增 4 项测试。

## 7. 修改文件

- `src/main/java/com/billing/ui/budget/BudgetsController.java`
- `src/main/java/com/billing/ui/family/FamilyCenterController.java`
- `src/main/java/com/billing/ui/recurring/RecurringController.java`
- `src/main/java/com/billing/ui/viewmodel/BudgetViewModel.java`
- `src/main/resources/fxml/budgets.fxml`
- `src/main/resources/fxml/family_center.fxml`
- `src/main/resources/fxml/recurring.fxml`
- `src/main/resources/css/base.css`
- `src/test/java/com/billing/ui/BudgetAndRecurringUiTest.java`
- `src/test/java/com/billing/ui/PlanningPagesUiTest.java`
- `src/test/java/com/billing/support/UiSnapshotTool.java`
- `docs/screenshots/phase3-e-batch3/`（25 张截图及渲染结果）
- `docs/V2_PHASE3_E_BATCH3_ACCEPTANCE.md`

## 8. 数据与 Git 安全

- 所有开发、测试和截图均使用 JUnit/临时目录中的隔离数据库。
- 未读取、修改或提交真实账本。
- 待提交文件检查未发现 `.db`、`.db-wal`、`.db-shm`、备份、日志、密码、PIN、密钥或用户配置。
- `git diff --check` 通过；实现检查点已建立。

## 9. 已知限制

- 储蓄目标的现有后端仅支持创建和查询，因此本批只提供真实可用的创建、查看和进度呈现；未伪造编辑、追加进度、完成或资金划转能力。
- 固定账单访客访问会被现有 Service 拒绝生成到期草稿；该拒绝由权限自动化测试验证。未为了截图放宽权限。
- 本报告仅建议第三批技术验收通过；视觉效果仍等待用户确认。

## 10. 暂停点

阶段三 E 第三批已完成并暂停。未经用户确认，不进入 E 第四批，也不进入阶段四 B–F。
