# P5-0-R4 开工基线

| 项目 | R3 历史 | R4 开工复核 |
|---|---|---|
| Git | `6bfc8d0` | `6bfc8d000182546d979e5df84146a6a611240176`，分支 `feature/trade-fusion-p4-r1-closure`，无已跟踪修改 |
| 用户文件 | 原目录和 P5 草案未跟踪 | `billing-acceptance/`、`docs/merge-analysis/`、`docs/project-cleanup/` 和既有 P5 草案保留 |
| 成本 | PASS | R3 决策仍为默认 MOVING_AVERAGE、保留 FIFO。迁移最高版本 V17 |
| R3 授权 | 9 项专项通过 | 重新核对 `TradeFinancialReportService.readAuthorized/readCostAuthorized`，会话、COST 及仓 SQL 检查仍在 |
| 测试 | 1269 项、17 跳过 | 历史数字，R4 按独立运行输出统计 |
| 工作台 | 待审计 | `TradeWorkbenchController.render` 读取全仓库存和全局财务汇总 |
| JavaFX | 未验证 | 本轮证据独立记录 |
| Mimosa | 未验证 | ZCode 安装目录存在历史插件，当前会话无 MCP 工具，进一步检查本地入口 |
| 保护资产 | 6/6，旧原件 112/112 | R4 对照原清单重新计算 |

R3 的验收、测试、权限整改、成本决策、提交链和根 Gate 0 决策保留。
