# P4_REGRESSION_REPORT

- 命令：`mvn -B clean verify`
- 起始 HEAD：`ccf8b14`（P4 提交前）
- 结果：

```text
BUILD SUCCESS
Tests run: 1125, Failures: 0, Errors: 0, Skipped: 2
Total time: 4:04 min
```

## 新增 UI 测试影响

- `NavItem.TRADE` 加入 `FxmlLoadTest.IMPLEMENTED`
- `FxmlLoadTest` 成功加载 `/fxml/trade_workbench.fxml` 并调用 `onShow`
- `DesignSystemTest`/`CommandPaletteTest`/`ShellUiTest` 通过
- 原有 2 个符号链接测试仍跳过，未修改/删除

## 未覆盖

- 真实 GUI 截图/视觉
- 端到端采购-销售写操作
- 性能/DPI
- JavaFX 手工交互（鼠标点击、表单）

```text
全量回归：PASS（1125/0/0/2）
P4 新功能验收：PARTIAL
```
