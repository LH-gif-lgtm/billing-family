# F2 Windows PDF 与打印验证

> 日期：2026-11-01
> 打印机：`Microsoft Print to PDF`（本机实际安装）
> 页面：A4 595.32 × 841.92 pt
> 生成方式：真实 JavaFX `PrinterJob` → Windows 打印驱动 → 系统“将打印输出另存为”对话框
> 驱动脚本：`src/test/java/com/billing/ui/report/F2PdfDriver.java`
> 状态：**多页 PDF PASS；单页验证使用同一系统打印作业第 1 页（未单独再跑一次单页打印）**。

---

## 1. 环境核验

```text
Get-Printer:
  Microsoft Print to PDF / Microsoft Print To PDF / PORTPROMPT:
```

- 未修改默认打印机、未修改系统安全策略、未安装 PDF 库。
- 输出目录：`%TEMP%\billing-f2\`。
- 打印内容使用隔离临时账本（H6 业务数据），不是真实账本。

## 2. 实测结果

| 项 | 结果 |
| --- | --- |
| 系统驱动 | Microsoft Print to PDF |
| 打印作业 | `Billing-F2-multi` |
| 页面数 | **6** |
| 文件 | `docs/phase5/artifacts/Billing-F2-multi-6pages.pdf` |
| 文件大小 | 165,466 bytes |
| SHA-256 | `0005188038c0f25b60df2c1b1820b85037b43b0d1df4c65e65332e767507c915` |
| 单页第 1 页 | `docs/phase5/artifacts/Billing-F2-page1-a4.pdf` |
| 单页大小 | 157,316 bytes |
| 单页 SHA-256 | `bb1eced4a5525bbd6dc8e81f93290442610f8b819e278c8e1722debd12c6f530` |
| 单页来源 | 从同一个系统打印作业中提取第 1 页，不是单独另一次打印 |

## 3. 自动检查（pypdf）

```text
pages = 6
每页 MediaBox = 595.32 x 841.92 pt
每页开头 = "Billing 专业财务报表" + 报表范围/比较期
每页末尾 = "第 X / 6 页 · 生成 ... · 仅包含当前身份可见数据"
```

- 每页页眉存在；
- 每页页脚/页码/总页数存在；
- 跨页表格出现“（续）”并重复列标题：
  - 第 2 页：`账户可见资金流（续）`
  - 第 3-5 页：时间/月内日/年度表格续页
  - 第 6 页：`年度月度趋势（续）`
- 中文可提取：`收入`、`支出`、`固定支出合计`、`账户可见资金流`、`年度月度趋势`；
- 金额可提取且完整：`¥12,000.00`、`¥2,099.00`、`¥9,901.00`、`¥2,000.00`；
- 表格金额没有因分页丢失（年度 11 月行在最后一页）。

## 4. 分页修复

第一次多页 PDF 的**第 1 页页脚缺失**：页面内容把页脚挤出打印区域。根因是分页只按数据行数限制，没有计算每个表格块的标题/表头高度。

修复：

- `ReportPrintPaginator.paginate(..., maxChunksPerPage)` 同时限制每页数据行数和表格块数；
- `ReportPrintService` 每页最多 18 行、7 个表格块；
- 新增 `ReportPrintPaginatorTest.limitsChunksPerPage`；
- 重新生成系统 PDF：**6 页，全部页脚存在**。

## 5. 未覆盖

1. 没有单独执行一次“单页打印作业”；单页验证使用多页作业第 1 页。
2. 没有 PDF 光栅化视觉截图（本机无 pdftoppm/Ghostscript/PyMuPDF）；已做文本、页数、页面尺寸、页眉/页脚/续页表头提取检查。
3. 图表在 PDF 中是否完整可见未做像素级检查；当前报表打印版式不包含图表（只包含表格/摘要）。
4. 打印驱动依赖 Windows，不保证跨平台。
