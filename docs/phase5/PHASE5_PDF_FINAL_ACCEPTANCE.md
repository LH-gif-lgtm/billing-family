# PHASE5 PDF FINAL ACCEPTANCE

> 日期：2026-11-02（RB 发行阻断清零轮）
> 打印机：Microsoft Print to PDF（未修改系统默认打印机）
> 结论：**单页 PASS；完整报告 PASS。**

## 1. 产品入口

报表中心「打印」现在弹出范围选择：

- 默认「当前报表」，标题显示当前页签名（例：当前报表：财务总览）；
- 可选「完整报告（全部页签）」；
- 可取消。

截图：`docs/screenshots/phase5-final-quality/rb2-print-scope-dialog.png`

## 2. 独立单页 PDF

测试数据：合成账本，当前页签「财务总览」。

| 项 | 结果 |
| --- | --- |
| 文件 | `docs/phase5/artifacts/Billing-F2-Final-single-1page.pdf` |
| 大小 | 113,432 bytes |
| SHA-256 | `924af4b25c125fa1525a4245773ee2fa0755ee5041a572874d347507025f67c9` |
| 页数 | **1** |
| 页面 | A4 595.32 × 841.92 pt |
| 页脚 | `第 1 / 1 页 · 生成 … · 仅包含当前身份可见数据` |
| 内容 | 仅财务总览（收入 12,000 / 支出 2,176 / 结余 9,824 / 储蓄率 81%） |
| 无内容 | 不包含分类表（`支出分类` 不在文本中） |
| 中文/金额 | pypdf 可提取 |

这是独立的单页打印作业，不是多页 PDF 的第一页拆分。

## 3. 完整报告 PDF

| 项 | 结果 |
| --- | --- |
| 文件 | `docs/phase5/artifacts/Billing-F2-Final-multi.pdf` |
| 大小 | 170,401 bytes |
| SHA-256 | `4c6845e58964c5fd6b3dee4b4662c29d8d7caaba8e106d2a7fac6dbcea6a8986` |
| 页数 | **6** |
| 页面 | A4 595.32 × 841.92 pt |
| 每页页眉 | `Billing 专业财务报表` + 范围/比较期 |
| 每页页脚 | `第 X / 6 页 · 生成 … · 仅包含当前身份可见数据` |
| 跨页 | 第 2–6 页「（续）」并重复列标题 |
| 中文/金额 | pypdf 可提取 |

逐页验证：

```text
1 595.32x841.92 header=True footer=True continued=False
2 595.32x841.92 header=True footer=True continued=True
3 595.32x841.92 header=True footer=True continued=True
4 595.32x841.92 header=True footer=True continued=True
5 595.32x841.92 header=True footer=True continued=True
6 595.32x841.92 header=True footer=True continued=True
```

## 4. 内容一致性

| 项 | 屏幕 | 单页 PDF | 完整 PDF |
| --- | ---: | ---: | ---: |
| 收入 | 12,000.00 | 12,000.00 | 12,000.00 |
| 支出 | 2,176.00 | 2,176.00 | 2,176.00 |
| 结余 | 9,824.00 | 9,824.00 | 9,824.00 |
| 固定支出 | 2,000.00 | —（当前页签未含结构） | 2,000.00 |
| 弹性支出 | 426.50 | —（当前页签未含结构） | 426.50 |

金额按整数分计算，无格式转换丢精度。

## 5. 打印权限

- 打印前控制器重载当前 actor 的报表快照，并校验 identity/generation；
- 打印预览窗口是模型窗口；注册了 `SecuritySession.onClearSensitiveState`，身份切换/退出时预览立即关闭；
- 实测：预览打开 → 退出当前身份 → 预览窗口消失，只剩登录窗口；
- 截图/窗口枚举：`rb5-preview-after-logout2.png`，窗口标题列表无「打印预览」。

## 6. 结论

**F2 PASS。** 当前报表和完整报告均可用；独立单页 PDF 与 6 页完整 PDF 均真实生成并通过页数、A4、页眉、页脚、页码、续页表头、中文/金额检查。
