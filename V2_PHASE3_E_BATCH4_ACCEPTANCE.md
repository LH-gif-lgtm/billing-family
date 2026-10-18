# Billing V2.0 阶段三 E 第四批验收报告

日期：2026-10-18
范围：财务分析、数据导入、数据安全、系统设置（Windows PC、本地离线）
基线：`phase3-ui-upgrade` / `72741fb4771634326baed122861c58ad79d5d4df`，开发前工作区干净
代码与截图安全检查点：`03bd85198c58b4fda6e2305e1d81e8417a5804a0`

## 实际完成

| 页面 | 视觉与交互调整 | 保留的业务行为 |
| --- | --- | --- |
| 财务分析 | 月度收支摘要突出、图表与分类表标题和说明更清晰；少量成员/分类记录时表格按内容收缩；图表点击进入账单列表 | 继续使用现有统计视图模型、授权查询、月份切换、CSV/Excel 导出及各图表数据源 |
| 数据导入 | 文件格式与预览顺序提示、紧凑的批次/档案/导出表、操作区靠近数据；访客禁用导入并清除上一管理员的导入元数据 | 保留五步向导、解析/校验/预览、重复风险、导入、撤销、档案管理及现有授权导出；没有添加虚构操作 |
| 数据安全 | 备份概览、风险说明和表格密度优化；选中备份后显示完整文件名；访客切换时清除备份、孤儿文件、残留文件与数据库路径 | 保留备份、校验、清理、恢复、回滚、二次验证与后台任务；未修改备份格式或恢复事务 |
| 系统设置 | 显示、数据、日志、关于页签统一留白和标题；即时保存提示更明确；日志表按内容调整高度 | 保留浅/深主题、大字号、应用信息、数据入口、审计日志和权限检查 |

共用危险操作确认弹窗的影响说明与按钮宽度已修正；“清理旧备份”实拍截图中，完整后果与“开始清理”按钮文字均可见，默认安全焦点仍在“取消”。沿用现有主题、图标和本地素材；没有新增联网能力或智能预测。

## 真实 JavaFX 截图

截图目录：[`docs/screenshots/phase3-e-batch4/`](docs/screenshots/phase3-e-batch4/)；共 38 张 PNG 与 1 份渲染异常记录（内容为“无渲染异常”）。截图由真实 JavaFX Stage、控制器、服务和临时 SQLite 账本生成，不是 FXML 静态预览。合成账本包含 24 笔账单及临时备份；另有空账本与访客会话。

| 页面 | 浅色 1586×992 | 深色 1586×992 | 150% 字号 | 特殊状态 |
| --- | --- | --- | --- | --- |
| 财务分析 | [浅色](docs/screenshots/phase3-e-batch4/batch4-report-light-1586x992.png) | [深色](docs/screenshots/phase3-e-batch4/batch4-report-dark-1586x992.png) | [大字号](docs/screenshots/phase3-e-batch4/batch4-report-large-1280x960.png) | [空账本](docs/screenshots/phase3-e-batch4/batch4-report-empty-1280x800.png)、[访客](docs/screenshots/phase3-e-batch4/batch4-report-guest-1280x800.png)、[趋势](docs/screenshots/phase3-e-batch4/batch4-report-trend-light-1586x992.png) |
| 数据导入 | [浅色](docs/screenshots/phase3-e-batch4/batch4-import-light-1586x992.png) | [深色](docs/screenshots/phase3-e-batch4/batch4-import-dark-1586x992.png) | [大字号](docs/screenshots/phase3-e-batch4/batch4-import-large-1280x960.png) | [访客](docs/screenshots/phase3-e-batch4/batch4-import-guest-1280x800.png)、[导入向导](docs/screenshots/phase3-e-batch4/batch4-import-wizard-select-file.png) |
| 数据安全 | [浅色](docs/screenshots/phase3-e-batch4/batch4-security-light-1586x992.png) | [深色](docs/screenshots/phase3-e-batch4/batch4-security-dark-1586x992.png) | [大字号](docs/screenshots/phase3-e-batch4/batch4-security-large-1280x960.png) | [访客](docs/screenshots/phase3-e-batch4/batch4-security-guest-1280x800.png)、[恢复页签](docs/screenshots/phase3-e-batch4/batch4-security-restore-light-1586x992.png)、[危险操作确认](docs/screenshots/phase3-e-batch4/batch4-security-cleanup-confirm.png) |
| 系统设置 | [浅色](docs/screenshots/phase3-e-batch4/batch4-settings-light-1586x992.png) | [深色](docs/screenshots/phase3-e-batch4/batch4-settings-dark-1586x992.png) | [大字号](docs/screenshots/phase3-e-batch4/batch4-settings-large-1280x960.png) | [操作日志](docs/screenshots/phase3-e-batch4/batch4-settings-logs-light-1586x992.png)、[访客日志](docs/screenshots/phase3-e-batch4/batch4-settings-logs-guest-1280x800.png) |

每页另有 1280×800、1440×900 的浅色截图及空数据截图。实拍核查：上述窗口尺寸下未见金额、图表标题或主要操作文字省略；少量数据的表格不再撑出大量空白行；大字号主要内容可滚动。真实 Windows 系统级 150% DPI 本轮没有独立改变系统缩放验证，不能把 JavaFX 150% 字号截图等同于该项通过。

## 测试、权限与数据安全

- UI 专项：`mvn -B "-Dtest=DashboardAndReportUiTest,ImportExportUiTest,SafetyRulesUiTest,SettingsAndThemeTest,FxmlLoadTest,DesignSystemTest" test`，54 项通过，0 失败、0 错误、0 跳过。新增访客切换测试，断言导入按钮禁用、导入/导出清单与备份清单清空。
- 真实窗口截图专项：`mvn -B '-Dtest=UiSnapshotTool#renderBatch4Pages' test`，1 项通过，0 失败、0 错误、0 跳过；`_failures.txt` 无渲染异常。
- 最终完整回归：`mvn -B clean verify`，**606 项通过，0 失败、0 错误、0 跳过，BUILD SUCCESS**。此为一次完整命令的结果，未与专项测试相加。
- 测试使用临时 SQLite 与合成凭据，没有操作真实账本。Git 变更只含 UI 控制器、视图模型、FXML、CSS、UI 测试与截图；没有修改 Service、Repository、数据库 Schema 或历史迁移。提交前检查 `git diff --cached --check` 通过；未加入数据库、备份、日志、密钥或用户配置。

## 修改文件

`src/main/java/com/billing/ui/`：`confirm/ConfirmDialogs.java`、`control/ContentDrivenHeight.java`、`importer/ImportExportController.java`、`report/ReportsController.java`、`security/DataSafetyController.java`、`settings/SettingsController.java`、`viewmodel/DataSafetyViewModel.java`、`viewmodel/ImportExportViewModel.java`。

`src/main/resources/`：`css/base.css`、`fxml/reports.fxml`、`fxml/import.fxml`、`fxml/security.fxml`、`fxml/settings.fxml`。

`src/test/java/`：`com/billing/support/UiSnapshotTool.java`、`com/billing/ui/FxmlLoadTest.java`。截图见上方目录。

## 遗留问题与结论

1. 图表点击进入当前身份可见的账单列表，但现有跨页面导航接口不支持自动带入被点中的分类/日期筛选，因此**不是精确过滤后的下钻**；本批没有越界修改已验收的账单页或新增服务接口。建议在后续获批的交互修复中处理。
2. Windows 系统级 150% DPI、真实大型导入文件的失败恢复实操与备份恢复完整点击流程，仍需人工专项复验；自动化与截图覆盖了 UI、访客权限、现有业务测试及危险操作确认外观。
3. 页面视觉仅完成技术自检，最终视觉是否通过仍由用户确认。本批在此暂停，不进入阶段三 F 或第四阶段。
