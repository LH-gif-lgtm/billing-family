# 正式 JavaFX 桌面 E2E 验证报告（隔离账本）

日期：2026-11-13
测试：`com.billing.ui.trade.TradeGuiE2ETest`
数据：JUnit `@TempDir` + `TempDb` 隔离 SQLite；真实登录窗口、主窗口、TabPane、按钮与 DialogPane。
未触碰真实 `%LOCALAPPDATA%\Billing`。

## 命令与结果

```powershell
$env:BILLING_P4_R2_GUI_DIR="build/gui-e2e"
mvn -q -o -Dtest=com.billing.ui.trade.TradeGuiE2ETest test
```

```text
Tests run: 19, Failures: 0, Errors: 0, Skipped: 1
Time elapsed: 497.3 s
```

唯一跳过：`nativeInventorySaveThroughWindowsPicker`
（需要独立 Windows 交互会话和 `BILLING_P5_NATIVE_EXPORT_DIR`），不是通过。

生成 272 张截图；代表性 10 张已归档到 `evidence/gui-e2e/`：
工作台、采购列表、三次收货、库存、成本、应付、销售退货、质量记录、退款付款、对账。

## 覆盖的正式桌面流程

- 双身份采购闭环：基础资料 → 草稿 → 提交 → 自审拒绝 → B 审核 → 三次部分收货 →
  库存/成本/应付。
- 采购筛选、编辑、详情、审批、收货。
- 销售/销售退货、采购退货、质量状态、退款付款。
- 应付/应收核销、资金流水、往来对账。
- 成本/库存/对账页面；身份切换与撤权后的页面刷新。
- 视觉矩阵：1280×720 至 1920×1080、浅/深主题、125%/150% 缩放（JavaFX 几何，不是真实显示器 DPI）。
- 1 万行资金流性能：`rows=10000 openMs=844 tabMs=78`。

## 边界

- 使用正式 Billing Service + 隔离测试账本，属于 V6 模式 2；不代表生产数据验收。
- 原生保存对话框测试仍跳过；真实 Windows DPI/多用户未验证。
- 本结果不能替代 Gate 0、真实 MDB、MSI 生命周期或发行批准。
