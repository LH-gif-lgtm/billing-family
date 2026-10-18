# Billing V2.0 阶段三 E 第三批视觉定向修复验收报告

## 1. 验收范围

本轮仅调整预算管理、储蓄目标和固定账单三个页面的 JavaFX 布局、FXML、CSS 与对应 UI 回归测试。未修改 Service、Repository、财务算法、数据库 Schema、迁移文件或权限规则，也未进入阶段三 E 第四批或第四阶段。

基线检查点：`1790bc0e9bc5eb9fe06d01dbe243704b7badeaf6`

## 2. 定向修复结果

### 2.1 预算管理

- 预算表格改为内容驱动高度，少量数据不再保留大面积固定空行。
- 编辑、启停、复制和删除操作移动到表格卡片底部，靠近当前选择内容。
- 进度栏同时显示进度条和百分比；修复中文全角括号导致百分比提取失败的问题。
- 提醒阈值列扩展至 210px，剩余/超支列扩展至 180px；150% 大字号下不再显示省略号。
- 金额、剩余额度、风险状态继续完整显示。

### 2.2 储蓄目标

- 顶部当月预算列表改为内容驱动高度，单条预算仅占一行高度。
- 目标卡片保留原信息结构，并用独立标题和颜色强化“已记录进度”与“目标金额”的区别。
- 保留“进度记录不代表真实转账或冻结资金”的提示。
- 未增加任何新的储蓄目标业务能力。

### 2.3 固定账单

- 固定账单规则表和待确认列表均改为内容驱动高度。
- 少量规则不再出现大量空行；大量数据达到上限后继续在表格内部滚动。
- 规则操作区及待确认操作区移动到对应表格卡片底部，减少视觉断层。
- 待确认 Tab、确认入账、跳过、暂停、恢复及防重复确认逻辑保持不变。

## 3. 修复前后高度

| 区域 | 修复前 | 修复后 |
| --- | --- | --- |
| 预算/固定账单表格 | 普通模式最小 336px；大字号最小 420px | 空状态 156px；1 条 84px；5 条 244px；7 条及以上上限 324px |
| 储蓄页当月预算列表 | FXML 预设 116px、最大 156px，且受通用样式最小 150px 影响 | 空状态 92px；1 条 56px；3 条及以上上限 152px |

高度均根据真实记录数计算，不填充假数据、不改变分页规则。达到上限后保留滚动、选择和操作能力。

## 4. 截断检查

- 预算提醒阈值：完整显示 `80% / 100% / 120%`。
- 预算使用进度：显示独立百分比，不再把完整金额表达式挤入进度列。
- 剩余/超支金额：1280×800 与 150% 大字号下均完整显示。
- 三个页面的主要金额、状态和操作按钮未发现省略、重叠或遮挡。
- 截图渲染异常记录：`（无渲染异常）`。

## 5. 真实 JavaFX 截图

截图目录：`docs/screenshots/phase3-e-batch3-fix/`

覆盖情况：

- 1586×992 浅色：三个页面均已生成。
- 1280×800：三个页面均已生成。
- 1440×900：三个页面均已生成，作为额外适配验证。
- 1586×992 深色：三个页面均已生成。
- 150% 大字号：三个页面均以 1280×960 生成。
- 空状态、单条数据、多条数据：三个页面均已生成。
- 预算创建、固定账单创建与确认、储蓄目标创建等主要弹窗已生成。
- 预算与储蓄页访客只读状态已生成。

代表截图：

- `batch3-budget-light-1586x992.png`
- `batch3-budget-large-1280x960.png`
- `batch3-savings-single-1586x992.png`
- `batch3-savings-dark-1586x992.png`
- `batch3-recurring-multi-1586x992.png`
- `batch3-recurring-pending-light-1440x900.png`

修复前截图保留在 `docs/screenshots/phase3-e-batch3/`，可与本轮目录直接对照。

## 6. 测试结果

### UI 专项测试

执行规划页面、设计系统、FXML 加载、预算与固定账单、家庭协作相关专项测试：

- 测试数：43
- 失败：0
- 错误：0
- 跳过：0
- 结果：通过

新增回归断言覆盖内容驱动高度、单条/多条/空状态、表格高度上限、提醒阈值宽度、剩余额度宽度和储蓄预算列表紧凑布局。

### JavaFX 截图任务

- 测试数：1
- 失败：0
- 错误：0
- 跳过：0
- 结果：通过
- 输出截图：31 张 PNG，另含 1 份无异常记录

### 完整 Maven 回归

最终执行 `mvn -B clean verify`：

- 测试数：605
- 失败：0
- 错误：0
- 跳过：0
- 构建结果：`BUILD SUCCESS`

完整回归过程中曾发现 UI 辅助类的局部变量名被架构文本扫描误判为 SQL 关键字；变量已改名，随后重新执行完整命令并全部通过。

## 7. 修改文件

- `src/main/java/com/billing/ui/control/ContentDrivenHeight.java`
- `src/main/java/com/billing/ui/budget/BudgetsController.java`
- `src/main/java/com/billing/ui/family/FamilyCenterController.java`
- `src/main/java/com/billing/ui/recurring/RecurringController.java`
- `src/main/resources/fxml/budgets.fxml`
- `src/main/resources/fxml/family_center.fxml`
- `src/main/resources/fxml/recurring.fxml`
- `src/main/resources/css/base.css`
- `src/test/java/com/billing/ui/PlanningPagesUiTest.java`
- `src/test/java/com/billing/support/UiSnapshotTool.java`
- `docs/screenshots/phase3-e-batch3-fix/`
- `docs/V2_PHASE3_E_BATCH3_VISUAL_REFINEMENT.md`

## 8. 数据与 Git 安全

- 所有截图使用临时测试账本和合成测试数据。
- 本轮变更不包含真实数据库、备份、日志、密码、PIN、密钥或用户配置。
- 未执行破坏性 Git 命令，未覆盖或丢弃既有成果。

## 9. 技术结论

三个页面的定向布局问题已解决，主要信息在普通、深色和 150% 大字号模式下保持完整；少量数据不再产生大面积无效空行，大量数据仍可正常滚动和操作。技术上建议通过本轮视觉定向修复，最终视觉结论等待用户确认。

本轮完成后暂停，不进入阶段三 E 第四批或第四阶段。
