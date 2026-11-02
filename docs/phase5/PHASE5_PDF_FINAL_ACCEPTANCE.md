# PHASE5 PDF FINAL ACCEPTANCE（F2）

> 日期：2026-11-02
> 打印机：Microsoft Print to PDF（未修改系统默认打印机）
> 驱动：真实报告节点 → JavaFX `PrinterJob` → 系统另存为对话框
> 结论：**多页 PASS；单页 BLOCKED（产品没有单页报表模板）。**

## 1. 多页 PDF

| 项 | 结果 |
| --- | --- |
| 文件 | `docs/phase5/artifacts/Billing-F2-Final-multi.pdf` |
| 大小 | 170,505 bytes |
| SHA-256 | `6f9930b2bec578349d84aa54b53e0ed1a4e509ef4f18301574472a5a7ae42801` |
| 页数 | 6 |
| 页面 | A4 595.32 × 841.92 pt |
| 每页页眉 | `Billing 专业财务报表` + 范围/比较期 |
| 每页页脚 | `第 X / 6 页 · 生成 … · 仅包含当前身份可见数据` |
| 跨页表头 | 第 2–6 页均出现「（续）」并重复列标题 |
| 中文/金额 | pypdf 可提取「收入」「支出」「固定支出」「¥12,500.00」「¥2,426.50」「¥10,073.50」 |
| 最后一页 | 内容完整，无意外空白页 |

逐页 pypdf 结果：

```text
1 595.32x841.92 header=True footer=True continued=False
2 595.32x841.92 header=True footer=True continued=True
3 595.32x841.92 header=True footer=True continued=True
4 595.32x841.92 header=True footer=True continued=True
5 595.32x841.92 header=True footer=True continued=True
6 595.32x841.92 header=True footer=True continued=True
```

## 2. 单页 PDF：BLOCKED

本轮没有把多页作业第 1 页冒充单页 PASS。

实测：

- 空账本（只初始化默认账户/成员，无账单）打印页数 = **5 页**；
- 正常合成账本打印页数 = **6 页**；
- 报表打印入口固定输出全部章节（总览、结构、分类、成员、账户、预算、时间、年度），没有“仅打印当前页/当前页签/仅总览”的产品入口；
- 强行只打印第 1 个节点得到的 PDF 页脚仍是 `第 1 / 6 页`，不是 `第 1 / 1 页`，因此 **不能作为单页验收证据**。

诊断文件保留：

- `docs/phase5/artifacts/Billing-F2-DIAGNOSTIC-subset-page1-of-6.pdf`
- SHA-256 `b3877784780c9b89d7672e522ad402ef64f93dba5e9440d6da2f7f356e50a09c`
- 1 页 A4，页脚 `第 1 / 6 页`；仅用于证明“只印第一页不等于单页报表”。

**F2.1 结论：BLOCKED。** 要完成真正的单页 PDF，需要产品新增“打印当前页/仅总览”入口或单页报表模板；本轮未擅自增加该功能。

## 3. 内容一致性

同一份合成数据：

| 项 | 屏幕 | CSV | XLSX | PDF |
| --- | ---: | ---: | ---: | ---: |
| 收入 | 12,500.00 | 12,500.00 | 12,500.0 | 12,500.00 |
| 支出 | 2,426.50 | 2,426.50 | 2,426.5 | 2,426.50 |
| 结余 | 10,073.50 | 10,073.50 | 10,073.5 | 10,073.50 |
| 固定支出 | 2,000.00 | — | 2,000.0 | 2,000.00 |
| 弹性支出 | 426.50 | — | 426.5 | 426.50 |

金额以整数分计算，未发现格式转换丢失精度。

## 4. 打印缺陷修复回顾

上一轮发现：多页 PDF 第 1 页页脚被内容挤出。根因是只按数据行数分页，没有计算表格标题/表头高度。

修复：`ReportPrintPaginator.paginate(..., maxChunksPerPage=7)` + 每页最多 18 行；`ReportPrintService` 同时限制行数和表格块数。修复后 6 页 PDF 每页都有页脚，跨页有续页表头。

## 5. 结论

- 多页：**PASS**；
- 单页：**BLOCKED，产品能力缺口**；
- F2 总体：**PARTIAL**，不能评为 A。
