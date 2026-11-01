# H3 导出、打印与 PDF

> 日期：2026-11-01
> 状态：XLSX 授权明细 Sheet、多页 A4 打印、页眉/页脚/页码、跨页重复表头、打印预览已实现；PDF 由 Windows 打印驱动生成，未引入 PDF 库。
> 未修改正式 dist、未创建标签、未 push。

---

## 1. XLSX 授权明细 Sheet

新增 `ReportDetailReport` 与 `ReportQueryService.details(actor, request)`：

- 只读取当前 actor 可见、当前期间内、未作废的账单；
- 收入/支出/转账都保留；转账在明细中 `countsInStats=false`，不会混入收支统计；
- 通过既有 `AuthorizedFinanceQueryService` 读取，不新建无授权 SQL；
- 上限 100,000 行；达到上限时 `truncated=true`，Sheet 内说明截断；
- 明细 Sheet 字段：时间、类型、金额、账户、分类、成员、备注、来源、计入统计、导入批次。

`ReportExportService` 新增：

```java
exportXlsx(report, detailReport, directory)
```

旧的两参数方法保留，不传明细时不生成明细 Sheet；UI 在用户点“导出 Excel”时按当前 actor/期间装载明细。

工作台导出流程：

```text
当前已加载的 ReportPackage
  → 校验 actor identity
  → 后台装载授权明细
  → 生成多 Sheet XLSX
  → 失败时不生成半成品（写文件前完成全部数据读取）
```

测试：`ReportExportServiceTest` 断言 `账单明细` Sheet 存在、包含表头与数据行；
`ReportAuthorizationTest` 断言管理员明细不含成员 PRIVATE 的 50 元，成员明细包含家庭 100 元与自己的 50 元。

---

## 2. A4 多页打印

### 2.1 分页

新增 `ReportPrintPaginator`（纯 Java，不依赖 JavaFX）：

- 每个页面最多 `rowsPerPage` 行数据；
- 表格跨页时，下一页生成新 chunk，标题追加“（续）”；
- 每个 chunk 携带同一组列定义，渲染器因此重复表头；
- 表格行不会在一行中间被截断。

`ReportPrintService.buildPages` 根据打印区域计算每页行数：

```text
rowsPerPage = max(6, (printableHeight - 150) / 18)
```

页面结构：

```text
页眉：Billing 专业财务报表 + 报表范围/比较期
表格 chunk：标题 + 列标题 + 数据行（跨页重复）
弹性空白
页脚：第 X / Y 页 · 生成时间 · 仅包含当前身份可见数据
```

### 2.2 打印内容

打印版式包含：

- 财务总览（含储蓄率）；
- 固定 / 弹性支出；
- 支出分类、收入分类；
- 成员分析；
- 账户可见资金流；
- 预算执行；
- 消费时间分布（星期/小时/月内日）；
- 预算超支构成；
- 年度月度趋势。

金额列右对齐；长文本使用省略号，不溢出单元格；每页固定 A4 页面节点尺寸。

### 2.3 打印预览

`ReportPrintService.print` 现在先打开“打印预览”窗口：

- 展示所有页面（阴影/白纸样式，可滚动）；
- “打印…”才进入系统打印对话框；
- 预览阶段不打印、不写文件；
- 打印按钮使用实际 `PageLayout` 重新分页，避免用预览尺寸误印；
- 失败经 `UiErrors` 提示，不静默。

### 2.4 测试

- `ReportPrintPaginatorTest`：2 项
  - 12 行 + 9 行、每页 6 行 → 4 页，续页重复列定义；
  - 3/4/3 行、每页 5 行 → 2 页，跨表边界分页。
- `ReportPrintLayoutTest`：80 行分类 → 真实 JavaFX 节点多页；每页断言页眉、页码/总页数、表格标题与列标题；续页断言“（续）”。
- 实测：

```text
Tests run: 4, Failures: 0, Errors: 0
BUILD SUCCESS
```

---

## 3. PDF

### 3.1 方案

不引入 PDFBox/iText/OpenPDF 等 PDF 库；使用 Windows 自带
`Microsoft Print to PDF` 打印机，经 JavaFX `PrinterJob` 输出。

### 3.2 依赖与安全评估

| 项 | 结论 |
| --- | --- |
| 新增运行时依赖 | 无 |
| 网络访问 | 无；仅本机打印子系统 |
| 新增 CVE 面 | 无新增第三方解析/渲染库 |
| 数据离开本机 | 否；PDF 文件由用户在系统保存对话框选择位置 |
| 文件内容 | 仅当前 actor 可见的报表数据；字段与界面一致 |
| 字体 | 使用系统 `Microsoft YaHei UI`；不嵌入字体，换机后字体由 Windows 提供 |
| 加密/权限 | 不提供 PDF 密码/权限设置；需要时由用户用系统工具处理 |
| 可重复性 | 依赖 Windows 打印驱动与系统字体，非 PDF/A |
| 自动化验证 | 打印驱动会弹出系统保存对话框；本次未做无人值守驱动级 PDF 断言，列为人工验收步骤 |

### 3.3 人工 PDF 验收步骤

1. 在报表工作台点击“打印”；
2. 检查预览页数、页眉、页脚、页码与跨页表头；
3. 点击“打印…”，选择 `Microsoft Print to PDF`；
4. 保存到独立临时目录；
5. 打开 PDF，检查：
   - 页数与预览一致；
   - 每页有“第 X / Y 页”；
   - 跨页表头重复；
   - 金额、中文、长文本无溢出；
   - 不包含无权限数据。

**当前状态**：未完成驱动级自动 PDF 断言；不得写成“PDF 已验证通过”。
若后续完成真实 PDF 文件与页数/内容检查，将更新本节并附路径与哈希。

---

## 4. 残余

1. 打印版式对超长文本使用省略号而非换行；需要完整文本时以 CSV/XLSX 为准。
2. PDF 依赖 Windows 打印驱动，不能保证跨平台一致性；这是不引入 PDF 库的代价。
3. 明细 Sheet 上限 100,000 行；超过时明确截断，不静默丢行。
4. 报表打印不包含 10 万行明细（明细只进 XLSX）；避免打印任务过大。
5. 打印预览为 JavaFX 渲染，系统对话框选择不同打印机后实际分页可能略有变化；打印时按实际 PageLayout 重新分页。
