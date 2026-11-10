# P5-1：测试结果
验证锚点：`be70dfc35a6ffdeed7c144cafb56d624ea2b3670`。
| 命令 / 证据 | 实际结果 |
|---|---|
| `mvn -o -B -f p5-prototype/pom.xml clean verify`，启用 `P5_PROTOTYPE_STAGE=true`，证据指向隔离临时目录 | 14 总计、14 通过、0 失败、0 错误、0 跳过；两个 Surefire XML 汇总，BUILD SUCCESS，17.127 秒 |
| 原型权限/数据负例 | 10 通过：空注入、无正式 classpath、A/B 仓、只读和无成本、精确多明细、跨仓、退款、质检及重启 |
| 原型实际窗口 | 4 通过：精确独立入口、八中心核心流程、权限/空/失败/加载、小窗字号与视觉矩阵。用真实 JavaFX 控件事件和 Stage；未模拟 OS 鼠标 |
| `mvn -o -B -f p5-prototype/pom.xml javafx:run` | 独立入口显示“Billing · 商贸工作台（合成数据原型）”，以窗口正常关闭后 Maven BUILD SUCCESS |
| 正式根工程临时源码副本 `mvn -B clean verify` | 1297 总计、1276 通过、0 失败、0 错误、21 跳过，167 份 XML 汇总，BUILD SUCCESS，05:38 |

正式默认跳过：19 个需要另设环境变量的 GUI 方法，2 个 Windows 符号链接用例。没有替代运行正式 GUI，也未将原型 14 项计入正式总数。正式根 POM、主源码、测试及迁移没有任何 diff。原型未访问正式账本。
