# PHASE5 REPORT CONTROLLER REVIEW（F4）

> 日期：2026-11-02
> 对象：`ReportCenterController` 及其协作对象
> 结论：**接受当前结构，不做大规模重写；补交互测试。**

## 1. 实测复杂度

| 指标 | 值 |
| --- | ---: |
| `ReportCenterController` 行数 | 1,233 |
| `@FXML` 注入点 | 136 |
| 任务引用 | 2 |
| ticket 字段 | 2 |
| 结果/状态字段 | 9 |
| 懒加载页签 | 7（总览/分类/成员/结构/账户/预算/年度） |
| 缓存键 | actor + session + permission/revision |

## 2. 结构图（数据流）

```text
ReportCenterController
  ├─ FXML 控件（136）→ 筛选/页签/导出/打印
  ├─ ReportCenterViewModel
  │    ├─ load(actor, period, comparison, topN)
  │    ├─ 懒加载各 ReportResult
  │    └─ 缓存键：actor + session + revision
  ├─ ExportService（CSV/XLSX）
  ├─ ReportPrintService / ReportPrintPaginator（A4 多页）
  └─ FxBackgroundTasks（2 个 ticket，取消/重试）
```

## 3. 实际风险检查

| 风险 | 结论 |
| --- | --- |
| Controller 直接执行数据库查询 | 否；通过 ViewModel/Service |
| 重复查询 | 有缓存键与懒加载；同一键命中缓存 |
| FX 线程阻塞 | 查询/导出/打印在后台任务；UI 更新回 FX 线程 |
| 旧任务覆盖新任务 | ticket/代际检查；本轮新增快速切换测试 |
| 取消后仍更新 UI | 取消状态显示「已取消」；测试覆盖 |
| 身份/权限撤销后旧缓存 | 缓存键含 actor/session/revision；安全测试覆盖 |
| 重复绑定 | 未发现新增重复绑定 |
| 异常吞掉 | 统一 `UiErrors`/`ReportResult.FAILED`；未发现静默吞掉 |
| 内存泄漏 | 未发现监听器无限增长；100K 峰值堆 563MB，GC 后 8MB |
| 复杂分支不可测 | 仍有；因此补了快速切换/取消/重试 |

## 4. 本轮新增测试

- `FxmlLoadTest.reportTabSwitchingAndCancelAreCoherent`：
  - 快速选择 6 个页签；
  - 等待年度表 12 行；
  - 无失败横幅；
  - 刷新 → 取消 → 显示「已取消」→ 再刷新恢复首屏。
- 既有缓存测试：
  - 相同键命中；
  - 数据版本失效；
  - 成员/成员×分类不串结果。

## 5. 是否重构

**不重构。** 理由：

1. 本轮真实缺陷不在 ReportCenterController，而在账单编辑/列表/搜索的绑定与 SQL；
2. 重写 1,233 行控制器会引入新的竞态与权限回归；
3. 现有任务/ticket/缓存结构已被测试覆盖；
4. 若后续继续加页签，应优先抽离 `ReportLoadCoordinator`，而不是现在一次性重写。

## 6. 结论

**F4 ACCEPTED RESIDUAL。** 结构复杂但可维护性风险已被测试约束；本轮没有为了“行数下降”做无证据重构。
