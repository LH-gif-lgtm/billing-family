# 真实 JavaFX 桌面授权复核

测试使用临时 SQLite、实际 FXML、真实登录窗口和主 Stage。测试在 JavaFX Application Thread 操作登录框、工作台 Tab、刷新和单据按钮，截图来自运行窗口的 Scene。未接管系统鼠标、键盘。

| 身份 | 实际操作 | 结果与截图 |
|---|---|---|
| 管理员 A | 登录、绑定身份、打开库存及成本页 | 两个授权仓，两条库存行和两条成本池。[登录](evidence/gui/final/r4-admin-login.png) · [库存](evidence/gui/final/r4-admin-inventory.png) · [成本](evidence/gui/final/r4-admin-cost.png) |
| 成员 B | 登录、首页、库存筛选及成本 | 仅 A 仓。仓筛选没有 B 仓，成本只有授权仓。[首页](evidence/gui/final/r4-B-summary.png) · [库存](evidence/gui/final/r4-B-inventory.png) · [成本](evidence/gui/final/r4-B-cost.png) |
| 成员 C | 登录、首页、库存筛选及成本 | 仅 B 仓，仓筛选没有 A 仓。[首页](evidence/gui/final/r4-C-summary.png) · [库存](evidence/gui/final/r4-C-inventory.png) |
| 成员 D | 登录、库存与成本页 | A 仓数量可见，成本列隐藏，成本页拒绝。[库存](evidence/gui/final/r4-D-inventory.png) · [拒绝](evidence/gui/final/r4-D-cost.png) |
| 撤销 B | 独立管理员会话撤销，B 在原窗口点击刷新 | 登录会话 ID 不变，行数归零，库存合计不再显示旧值。[撤销后](evidence/gui/final/r4-B-revoked.png) |
| 库存回归 | 管理员开启卡片、流水和原始单据 | 实际弹窗出现，并完成筛选和独立复算。[卡片](evidence/gui/final/r5-ledger-card.png) · [流水](evidence/gui/final/r5-ledger-flow.png) · [原始单据](evidence/gui/final/r5-ledger-document.png) |

库存 CSV 已在服务测试验证允许导出、越仓拒绝、拒绝前后目标文件完整和实际 CSV 内容。上述桌面用例未操控 Windows 原生文件选择器。旧财务报表的会话验收为服务测试，未把会计凭证页或成本页当成该旧报表的完整 GUI。未取得全部 R4 桌面准入场景证据，GUI 门禁为 PARTIAL。

最终独立 GUI 套件 16/16，JavaFX 测试耗时 483.3 秒。套件生成 265 张 PNG，仓库收录最终运行中对应本轮权限和库存穿透的 22 张。初次专项的截图未被覆盖。完整日志定位和哈希见 [测试报告](P5_R4_TEST_REPORT.md)。
