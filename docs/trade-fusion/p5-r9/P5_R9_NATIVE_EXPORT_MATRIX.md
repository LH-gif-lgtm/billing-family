# P5-R9 原生 Windows 保存框异常矩阵

**结论：异常矩阵已真实执行并通过；载体为工作区保留的 R6/R7 测试修改（按 R9 规则不覆盖、不据为已有）。**

## 执行方式

`TradeGuiE2ETest#nativeInventorySaveThroughWindowsPicker`（`BILLING_P5_NATIVE_MATRIX=1` + `BILLING_P5_NATIVE_EXPORT_DIR` 指向新目录）通过产品真实控件触发 `FileChooser.showSaveDialog`；PowerShell 校验 Java 测试进程 PID、`#32770` 对话框类与标题后，用 UIA/窗口消息驱动原生按钮。未调用测试端导出服务制作文件，未触碰正式账本。

运行时间：2026-11-11 20:21，`Tests run: 1, Failures: 0, Errors: 0, Skipped: 0, BUILD SUCCESS`（22.27 s）。
证据目录：`evidence/native-matrix-20261111-202130/`。

## 场景矩阵

| 场景 | 类型 | 驱动证据（UIA 日志） | 结果 |
|---|---|---|---|
| 覆盖确认保存 | 真实 UIA | 校验 owned prompt + `Confirm Save As` 标题 + `TDM_CLICK_BUTTON 6` | 目标文件被新 CSV 替换；审计新增恰好 1 条成功 |
| 拒绝覆盖 | 真实 UIA | 校验 owned prompt + `TDM_CLICK_BUTTON 7` | 原文件 sentinel 保持不变，无新文件 |
| 空文件名 | 真实 UIA | 置空文件名后保存：`Empty input did not close picker` | 对话框未选择文件，未创建目标 |
| 无效文件名（`invalid<name.csv`） | 真实 UIA | 原生校验提示 `WM_COMMAND 1` | 未创建文件 |
| 路径不存在（`missing-directory\invalid.csv`） | 真实 UIA | 原生校验提示 `WM_COMMAND 1` | 未创建文件 |
| 不可写目录（ACL 拒绝 ADD_FILE） | 真实 UIA + ACL 故障注入 | owned prompt 后拒绝（`TDM_CLICK_BUTTON 7`） | 目录 0 个文件；测试前后 ACL 恢复 |
| I/O 失败（目标文件被 NO_SHARE_DELETE 锁定） | 真实 UIA + 文件服务故障注入 | 覆盖确认后发布失败 | 原文件内容不变；临时 `.tmp` 全部清理（WatchService 取证） |
| 保存框停留期间撤权 | 真实 UIA + 会话撤权 | 独立会话撤销 EXPORT 后保存 | 未生成文件，刷新后入口禁用 |

## 分类口径

- **真实 UIA 测试**：上表 8 个场景全部经过真实原生对话框按钮与文件名输入。
- **文件服务故障注入**：ACL 拒绝写入、文件锁占用（NO_SHARE_DELETE）。
- **未验证的系统故障**：磁盘写满、网络盘断连、杀毒软件拦截等系统级异常未覆盖，不宣称已验证；本轮矩阵覆盖 R4 阻断项列出的四类（空文件名、无效/不可写路径、覆盖、IO 失败清理）。

## 与产品代码的关系

矩阵驱动的是产品导出入口（`FileChooser.showSaveDialog` + 发布服务）；测试载体位于工作区保留的 R6/R7 修改：

- `src/test/java/com/billing/ui/trade/TradeGuiE2ETest.java`（`BILLING_P5_NATIVE_MATRIX` 分支、`nativeExportDeniedDirectory`、`nativeExportLockedDestination`、`exportAuditCount`）
- `src/test/resources/ui/native-save-picker.ps1`（`Reject` / `RejectEmpty` / `RejectOrClose` / `OverwriteYes` / `OverwriteNo` 场景）

按 R9 任务书“不覆盖现有 R6/R7 遗留修改”，这些文件保持未提交状态，本轮只运行取证据。这意味着证据可由当前工作区复现，但不可由提交链单独复现——在资产与提交链报告中如实标注。
