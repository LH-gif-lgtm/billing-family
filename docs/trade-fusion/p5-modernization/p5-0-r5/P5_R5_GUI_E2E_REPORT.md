# P5-0 R5：真实 JavaFX 窗口验收

证据类型：实际运行的 JavaFX Stage + 控件级自动化 + 同一隔离 SQLite；快照来自窗口 Scene。**未使用人工 OS 鼠标或原生文件选择器，不属于系统 DPI 验收。**

`inventorySourceLinkAuthorizationThroughRealWindows`：通过，Surefire 方法耗时 16.655 秒。

1. 管理员真实登录；A/B 仓、SKU 及期初采购作为合成夹具置入。调拨由真实表单创建并提交，由另一身份在窗口审核、调出 5、调入 2。
2. A-only / B-only 分别真实登录，打开库存、选择行、点击库存流水。表格背后的模型无母单号、来源 ID、子单 ID，单号列为“受限业务单据”；将合成母单号输入搜索框均无匹配。
3. A+B 登录并输入同一编号，选择授权行成功打开原始子单窗口；关联母单同样通过服务授权，成本没有自动授予。
4. 管理员撤销 A-only 的仓范围后，仍在该成员原会话点工作台“刷新”，库存表清空。最终隔离库余额 A 15、B 2、系统在途 3；母单累计调出 5、调入 2，两笔移动。无业务写入由读侧权限检查产生。

| 场景 | Stage 截图 |
| --- | --- |
| 调拨部分履约 | [调出 5](evidence/gui/03-partial-ship.png) · [调入 2](evidence/gui/04-partial-receive.png) |
| A 单仓流水、搜索、同会话撤权 | [本仓流水](evidence/gui/A-ledger.png) · [搜索无匹配](evidence/gui/A-search.png) · [撤权刷新](evidence/gui/A-revoked.png) |
| B 单仓反向验证 | [本仓流水](evidence/gui/B-ledger.png) · [搜索无匹配](evidence/gui/B-search.png) |
| 双仓完整追溯 | [流水](evidence/gui/AB-ledger.png) · [搜索](evidence/gui/AB-search.png) · [真实原单](evidence/gui/AB-original.png) |

本轮同时运行采购、销售、供应商付款、R4 退货退款、R5 综合台账、调拨部分履约和质量部分报损窗口回归。合计 **8/8 通过**，0 失败、0 错误、0 跳过，测试类耗时 275.2 秒，BUILD SUCCESS。截图只归档与本次专项直接相关的 10 张，未把登录画面、真实账本或任一 OS 桌面截图混入。
