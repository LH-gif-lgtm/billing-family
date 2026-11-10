# 原生窗口操作摘录（隔离、合成数据）

每项均核对 Java 所有者 PID、#32770 及预期窗口标题；验证提示时核对 HWND 所有者。以下为最终 1/1 成功执行的控制记录摘要，不是人工鼠标操作：

- cancelled：关闭正常。
- empty：输入读回为空；原生框保持打开且未选文件。
- invalid-name、invalid-path：出现本次窗口拥有的验证提示，WM_COMMAND 1 确认并退出。
- denied-directory：验证不可写提示的所有者，对替代目的地发送任务对话框按钮 7，关闭正常。
- replace-confirm：核验覆盖提示，任务对话框按钮 6。
- replace-decline：核验覆盖提示，任务对话框按钮 7。
- locked-publication：核验覆盖提示，按钮 6 后通过真实 NTFS 文件锁触发发布失败；观察暂存文件创建、删除，断言旧文件字节不变。
- saved、member-saved、revoked：原生窗口正常关闭；后置文件和审计断言见验收报告。
