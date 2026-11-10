# P5-R8 提交链

- 分支：`feature/trade-fusion-p4-r1-closure`
- 接管 HEAD：`8451f32ec07d7b2c95dee8428d44483de0e1fd6b`
- 状态：本地提交，未 push

| 提交 | 内容 |
|---|---|
| `1869225` | 原型演示场景切换、隔离重置、权限边界测试和基线/场景文档 |
| `4dcb0af` | 真实 JavaFX 场景切换验收与截图证据 |

## 工作区边界

以下 R6/R7 遗留修改仍保留，不纳入本轮场景提交：

- `src/test/java/com/billing/ui/trade/TradeGuiE2ETest.java`
- `src/test/resources/ui/native-save-picker.ps1`
- `tools/trade/R6CallGraph.java`

用户原有未跟踪目录、R6/R7 工具与历史证据全部保留。未执行 reset、clean 或 push。
