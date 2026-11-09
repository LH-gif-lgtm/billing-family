# Windows 原生库存 CSV 导出

本轮用新隔离 SQLite 和实际 JavaFX 库存页。控件触发产品的 `FileChooser.showSaveDialog`；PowerShell 验证 Java 测试进程 PID、对话框标题和原生窗口类，写入并回读文件名，再向同一原生窗口发送保存/取消消息。没有调用测试端 ExportService 制作文件，没有占用前台鼠标键盘，也没有触碰正式账本。截图使用窗口本身的渲染输出，不是桌面坐标裁切。

| 场景 | 证据与结果 |
|---|---|
| 管理员授权保存 | 实际产生 UTF-8 BOM CSV，17 字段；含合成中文、授权仓、整数缩放数量和分币金额；审计 `inventory.ledger.export` 断言通过 |
| 取消 | 管理员使用原生取消按钮后未创建目标文件 |
| 成员 B 无 EXPORT | 登录后库存仍可看，导出按钮禁用 |
| 成员 B 获得单仓 EXPORT、无 COST | 原生保存的 CSV 仅有 RET-WH，账面 15；另一仓不在文件中，两个成本字段未披露 |
| 保存框停留期间撤权 | 管理员 A 从独立会话撤销成员 B 的 EXPORT；B 保持同一会话，确认保存仍没有生成文件；刷新后入口禁用；无残留 `.tmp` |
| 输出 ACL | 一个实际成功文件检出 6 条继承规则、0 条显式规则；未为测试修改 Windows ACL |
| 空文件名、路径无效/不可写、覆盖、IO 失败 | 没有完成整个原生异常矩阵。没有覆盖用户原有文件；不能以服务专项替代原生验证 |

最终独立运行 `target-p5-closure-native-final-r2.log`：1 项、0 失败、0 错误、0 跳过，BUILD SUCCESS，用例 44.26 秒。 [保存前](evidence/export/native-final-r2/before.png) · [保存后](evidence/export/native-final-r2/saved-stage.png) · [成员初始拒绝](evidence/export/native-final-r2/member-denied.png) · [成员撤权后](evidence/export/native-final-r2/revoked-stage.png)。本次窗口捕获有 DPI 裁切，不将不完整图作为证据；另一次在相同产品代码上实际成功保存时取得的[无遮挡原生窗口图](evidence/export/native-evidence/saved-native.png)完整可见，后续操作以最终独立运行结果为准。

- [管理员 CSV](evidence/export/native-final-r2/saved.csv)：347 字节，SHA-256 `97176e2337be3e784685b2c0f173ec990eb1ae769a20dde55af99884c4c00c57`。A 仓账面 20、单位成本 5.00、总库存成本 100.00，另一授权仓是零库存记录。
- [成员 CSV](evidence/export/native-final-r2/member-saved.csv)：256 字节，SHA-256 `c188508fd2197d1275092e16c25324aa6f6863ab9bc853b3d8b31eb7e7b62120`。本版 CSV 用 0 表示成本字段被屏蔽，不能解读为实际成本为零。

只在运行时指定新的 `BILLING_P5_NATIVE_EXPORT_DIR`。测试不会覆盖已有结果文件。除 Git 中选取的证据外，诊断日志和失败尝试保留本地，未与成功证据混算。
