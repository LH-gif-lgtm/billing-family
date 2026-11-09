# 旧财务报表真实桌面复核

2026-11-10，隔离 SQLite。真实 JavaFX Stage、真实登录窗、使用 JavaFX 控件执行导航；不是人工鼠标录屏。专项 `legacyPostedVoucherPageThroughRealWindows` 1/1 通过。

| 身份 | 实际操作 | 结果 |
|---|---|---|
| 管理员 A | 登录 → 商贸工作台 → 刷新 → 会计 | 展示隔离测试账本已过账凭证；行数和已授权 Service 结果一致 |
| 成员 B | 登录 → 会计 → 在不退出的情况下撤销 REPORT_FINANCE/BROWSE → 刷新 → 会计 | 撤权前有数据表，撤权后只见权限态；原会话 ID 不变 |
| 成员 C | 登录 → 会计 | 无会计权限，无凭证表格 |

[A 登录](evidence/gui/closure-voucher-A-login.png) · [A 凭证](evidence/gui/closure-voucher-A-posted.png) · [B 撤权前](evidence/gui/closure-voucher-B-posted.png) · [B 撤权后](evidence/gui/closure-voucher-B-revoked.png) · [C 无权限](evidence/gui/closure-voucher-C-posted.png)。

实际功能边界：商贸工作台 `会计` 只有最近 50 张已过账凭证；没有报表选择器、日期或筛选、明细按钮和会计导出入口。试算平衡、损益、资产负债、现金流及总账主要是既有 Service 能力，并没有对应的旧报表桌面入口。库存页的 `成本` 是既有估值/成本入口，沿用 R4 多身份测试；不是专业会计报表页。实际授权链见[读取报告](P5_CLOSURE_LEGACY_READ_AUTH_REPORT.md)。

因此凭证现有页面的显示和撤权已验证；完整旧报表的日期→查询→明细→报表导出链不能在现产品上执行。未添加不存在的 UI，不将 Service 测试替代真实操作。此门禁仍需对功能边界作准入裁定。
