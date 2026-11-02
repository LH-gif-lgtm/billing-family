# PHASE5 FINAL QUALITY BASELINE（F0）

> 日期：2026-11-02
> 分支：`phase5-professional-reports`
> 任务：PHASE5-FINAL-QUALITY-GATE-01
> 结论：F0 基线可信；旧候选对应生产代码；GUI/PDF 能力可用但有明确限制。

## 1. Git 基线

| 项 | 实测 |
| --- | --- |
| 起始 HEAD | `bca80f372de49dc589257fd7bbe47d836db956fa` |
| 起始工作区 | clean |
| Phase 5 分支 | `phase5-professional-reports` |
| Phase 4 标签 | `billing-phase4-final` 仍指向 `488713a`，未修改 |
| 标签列表 | phase2/phase3/phase4 历史标签完整；未创建 Phase 5 标签 |
| 候选构建 HEAD | `03942d08085f79fa930609f5314c7d777d2a6c8e` |
| `03942d0..bca80f3` | 仅 4 份文档 + 2 张截图；无生产代码、测试、资源、FXML、CSS、打包脚本变化 |

因此起始旧候选（JAR `96cfd3f3…`）仍对应最新生产代码；但本轮发现了真实缺陷并修改了生产代码，最终候选必须重建。

## 2. 旧候选包审计

路径：`%TEMP%\Billing-2.1.0-Final-Candidate\Billing`

| 项 | 结果 |
| --- | --- |
| 文件 | 187（186 项 SHA256SUMS） |
| app JAR | 31（billing.jar + 30 依赖；另运行时目录含 JavaFX 等） |
| junit/opentest4j/apiguardian | 无 |
| data/backup/log 测试残留 | 无 |
| EXE SHA-256 | `0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91` |
| JAR SHA-256 | `96cfd3f3662374bd86856ae36ee384d285666a89e0729edee58ea9bf35836117` |
| CFG SHA-256 | `b8e92744866521f27801db0c50d1c657c672b9f422bfa94cfb34b12cac973c36` |
| SHA 校验 | 全部 OK |
| 签名 | NotSigned（未伪造） |

## 3. GUI 自动化能力

真实候选 `Billing.exe`、真实 Windows 窗口、真实 UIA：

- 可获取 JavaFX 窗口、按钮、文本、Edit、ComboBox、TabItem、DataItem；
- 键盘 `SetFocus + Space/Enter` 可触发大部分控件；
- 鼠标点击在窗口激活后可用；
- UIA `InvokePattern` 对打开模态框的按钮会阻塞，不能用于「作废」「详情」「备份」等动作；
- `VoidReasonDialog` 自身 HWND 的 UIA 节点为 0，只能通过对话框截图定位「作废」按钮坐标并点击；这是本轮记录的自动化限制，不是产品缺陷；
- JavaFX 原生「另存为」对话框由 PowerShell/AWT Robot 完成；
- 前台窗口锁需要 `AttachThreadInput + BringWindowToTop`，已封装在 `docs/phase5/tools/f1-common.ps1`。

## 4. PDF 工具

| 项 | 结果 |
| --- | --- |
| Microsoft Print to PDF | 已安装，Port `PORTPROMPT:` |
| 其他打印机 | OneNote、WPS PDF；未修改默认打印机 |
| PDF 读取 | pypdf 6.14.2 |
| 页面检查 | 页数、A4 尺寸、文本提取可用 |
| 单页能力 | **产品没有单页报表模板**：空账本仍打印 5 页；见 F2 文档 |

## 5. 本轮新增/修改

生产代码修复 5 项（详见 `PHASE5_FINAL_QUALITY_GATE_REPORT.md`）：

1. 编辑账单在二次验证过期时不弹 PIN；
2. 切换收入/支出后快捷分类不刷新；
3. 新增账户没有可见范围选择，且创建前不预检二次验证；
4. 账单列表「作废/撤销作废」按钮绑定错误，选中后仍禁用；
5. 关键词搜索把 `remark IS NULL` 的账单错误纳入结果。

## 6. 基线结论

**F0 通过。** 旧候选来源可追溯；本轮所有生产修改都有缺陷证据和回归测试；最终候选从修复后的 HEAD 重建。
