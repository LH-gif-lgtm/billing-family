# G12 — 最终候选真实 PDF 与打印验收

日期：2026-11-02
候选：`%TEMP%\Billing-2.1.0-RC-dba2cdd\Billing`（G10/G11 后临时 RC；G16 会重建最终候选）
打印机：`Microsoft Print to PDF`

## 1. 单页 PDF

命令（真实 JavaFX 打印链，`ReportPrintService.buildPages` + `PrinterJob`）：

```
F2PdfDriver <candidate> evidence/g12/report-single.pdf single
```

结果：

- 文件：`evidence/g12/report-single.pdf`
- 大小：113,448 bytes
- SHA-256：`eb814520e81f0f99277da4fc026096d96b55a43309416eb6ba473e8eab1f403c`
- 页数：1
- 页面尺寸：595.32 × 841.92 pt（A4）
- 页脚：`第 1 / 1 页`
- 内容：财务总览 2026 年 11 月；收入 ¥18,500.00、支出 ¥6,349.30、结余 ¥12,150.70
- 中文、金额正常；无空白页。

## 2. 完整报告 PDF

结果：

- 文件：`evidence/g12/report-full.pdf`
- 大小：170,308 bytes
- SHA-256：`66d8b0b17258e050b25d92e522b32c3cb3dc42f9350e69787161422397c4e265`
- 页数：6
- 每页尺寸：595.32 × 841.92 pt（A4）
- 页脚：`第 1 / 6 页` … `第 6 / 6 页`
- 页眉：`Billing 专业财务报表 · 财务总览 · 2026 年 11 月 · 对比 2026 年 10 月`
- 内容：财务总览、分类、账户资金流、预算、消费时间、年度趋势；续页表头存在。
- 文本提取：`evidence/g12/pdf-text.txt`、`pdf-footers.txt`

## 3. 打印链说明

- 使用最终候选的 `ReportPrintService.buildPages` 和系统 `PrinterJob`，不是截图拼 PDF。
- 不是“打印预览 PASS 代替 PDF”：PDF 文件真实存在、可被 pypdf 解析、页数与页脚可验证。
- 此轮为服务/打印驱动验收，不是人工点击“打印”对话框；系统保存对话框由驱动 watcher 自动填入路径。

## 4. 未覆盖

| 场景 | 状态 |
| --- | --- |
| 空账本 PDF | NOT TESTED |
| 大量交易跨很多页 | NOT TESTED（当前 6 页） |
| 超长分类/成员/账户名称 | NOT TESTED |
| 深色主题打印 | NOT TESTED |
| 150% 缩放打印 | NOT TESTED |
| 无打印机 | NOT TESTED |
| 用户取消打印 | NOT TESTED |
| PDF 保存路径失败 | NOT TESTED |

## 5. 结论

单页与完整报告 PDF 在候选运行时上真实生成并通过页数/尺寸/页脚/文本检查。异常场景仍未覆盖，G12 为 **PASS（核心 PDF）/ PARTIAL（异常场景）**。G16 重建最终候选后必须用同一命令重跑并更新哈希；若代码不变，PDF 内容应一致。
