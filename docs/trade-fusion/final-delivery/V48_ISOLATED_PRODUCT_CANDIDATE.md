# V4.8 隔离集成产品候选（ISOLATED_INTEGRATION_CANDIDATE）

- 日期：2026-11-17；定位：**隔离集成候选，不是正式发行包**
- 结论：**单入口、单 Stage、单身份会话、正式业务服务、隔离 SQLite、25 数据集、现代报表、智能库存、
  数据安全页、关闭重启持久化 —— 已可实际启动操作**

## 1. 候选定义

| 属性 | 值 |
|---|---|
| 名称 | `ISOLATED_INTEGRATION_CANDIDATE`（V4.8） |
| 启动入口 | `com.billing.formal.isolated.UnifiedIsolatedApp`（`Start-UnifiedIsolatedApp.ps1`） |
| 主窗口 | 单 Stage：`UnifiedProductShell`（顶部栏 + 导航 + 内容区 + 状态栏） |
| 数据 | 隔离 SQLite（`billing.isolated.home` 显式目录；默认 `build/formal-isolated-unified`） |
| 身份 | 正式认证服务（隔离账本内首次初始化；重开幂等重建开发凭据） |
| 业务 | 正式 Service/Repository/FXML（商贸工作台/财务分析/数据安全/家庭中心） |
| 报表 | 25 数据集浏览器 + 正式报表页（多字段排序/聚合/分页/导出/方案） |
| 智能库存 | 决策中心（安全/补货/预测/异常/呆滞/资金/调拨/追溯；临时参数） |
| 备份恢复 | 正式 `security.fxml`（数据安全页） |
| 退出/重启 | stop() 关闭数据库；重启复用同一账套（种子幂等） |
| 明确禁止 | 不自动寻找真实账本、不发现真实 MDB、不连正式数据源、不写正式发行目录 |

## 2. 启动方式（验收）

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tools\acceptance\Start-UnifiedIsolatedApp.ps1
```

- 账户初始化：隔离账本首次启动由 bootstrap 创建开发身份与操作员（不涉及真实用户）；
- 业务数据：期初 10 件 @100.00、采购订单、销售订单（验收夹具，非真实数据）；
- 关闭重启：同一目录重启后数据保留（Stage 测试已验）。

## 3. 与正式发行物的关系

- 正式 ZIP 候选（V4.9 范围）仍由正式 `src/main` 构建；本候选为 dev 模块运行形态，**不进入发行 ZIP**；
- 如未来要把 25 数据集/决策中心并入正式载荷，需要 B1/C 审批 + 正式载荷变更流程
  （`V41_APPLICATION_INTEGRATION_AUDIT.md` §5 的差异已备审）。

## 4. 验收证据

- `UnifiedProductShellStageTest` 3/0/0/0（导航/跨模块/重启/撤权）；
- `UnifiedIsolatedStageTest` 1/0/0/0；`DecisionCenterStageTest` 2/0/0/0；
- 全 reactor 322/0/0/0（2026-11-17 实测）。

## 5. 限制（如实）

- 候选含开发凭据重建逻辑（隔离账本重开时重置一次开发凭据；随机口令不落盘）；
- 深色主题为壳级最小实现；DPI 矩阵/长时运行属 V4.9；
- 临时决策参数（`NON_PRODUCTION_PROVISIONAL_PARAMETERS`）不得用于真实采购。
