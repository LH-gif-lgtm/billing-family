# P5-R8 提交链

- 分支：`feature/trade-fusion-p4-r1-closure`
- 接管 HEAD：`8451f32ec07d7b2c95dee8428d44483de0e1fd6b`
- 状态：本地提交，未 push

| 提交 | 内容 |
|---|---|
| `1869225` | 原型演示场景切换、隔离重置、权限边界测试和基线/场景文档 |
| `4dcb0af` | 真实 JavaFX 场景切换验收与截图证据 |
| `887019e` | 智能经营分析中心（9 条固定阈值规则）、全局搜索七类对象扩展、真实 Stage 抽屉测试与截图证据 |
| `174590c` | 仓库级 Mimosa git-gate 部署（pre-commit/pre-push，高危阻断）与安全验收报告：R7 控制组 14 例 SQL 注入 + 故障注入 + 大输出闭环；深扫重跑 inconclusive 如实记录 |
| `6499530` | R8 全量回归（正式 1297 + 原型 17）与最终验收、测试报告文档 |
| `e84f748` | 驾驶舱待办队列 7 项扩展与智能分析联动；真实 Stage 断言与截图 |
| `69023c3` | 合成体积性能基准（2,000 订单规模毫秒级）与性能报告 |
| `b362fd6` | 报表预览合计行与真实 Stage 断言 |
| `0faf4cc` | R8 最终资产复核（6/6 + 112/112 + 31/31）与收尾文档 |

## 工作区边界

以下 R6/R7 遗留修改仍保留，不纳入本轮场景提交：

- `src/test/java/com/billing/ui/trade/TradeGuiE2ETest.java`
- `src/test/resources/ui/native-save-picker.ps1`
- `tools/trade/R6CallGraph.java`

用户原有未跟踪目录、R6/R7 工具与历史证据全部保留。未执行 reset、clean 或 push。
