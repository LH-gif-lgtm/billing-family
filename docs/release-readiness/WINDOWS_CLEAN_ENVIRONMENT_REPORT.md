# G5 / R4 — Windows 干净环境验证

日期：2026-11-02
结论：**BLOCKED（无法创建/登录干净 Windows 环境）；仅完成“无 JDK PATH + 中文/空格路径”部分 smoke。**

## 1. 环境探测

| 能力 | 实际 |
| --- | --- |
| Windows Sandbox | 未安装（`WindowsSandbox.exe` 不存在） |
| VirtualBox | 未安装 |
| VMware | 未安装 |
| Hyper-V 管理 cmdlet | 无 `Get-VM` |
| 提升权限 | 不可用；无法启用 Windows 功能或创建本地用户 |
| 现有本地账户 | `CodexSandboxOffline` / `CodexSandboxOnline` 存在，但无登录凭据；不能用于交互式干净桌面 |
| 当前用户 | `L.L`，开发机账户 |

因此无法在当前会话中完成：

- 新建 Windows 虚拟机；
- 新建干净本地用户并登录；
- 在无 JDK/Maven/源码的独立桌面执行 22 步业务链。

这些项目必须标记 **BLOCKED**，不能写成 PASS。

## 2. 可执行的部分（已执行）

最终候选复制到：

```
C:\Users\L.L\AppData\Local\Temp\发行 验证 候选\Billing
```

子进程设置：

- `JAVA_HOME` 为空；
- `PATH=C:\Windows\System32;C:\Windows`（不含 JDK/Maven）；
- 从中文+空格路径启动 `Billing.exe`。

结果：**PASS**。登录窗口显示，835×617；截图 `docs/release-readiness/evidence/g5/g5-01-no-jdk-chinese-space-path.png`。

该测试能证明“启动器不依赖开发机 JDK”，但不能证明：

- 干净机器首次初始化；
- 普通用户权限；
- 备份/导出目录不可写；
- 磁盘满；
- 数据库被占用；
- 完整 22 步业务链。

## 3. 必须由用户决定

- 是否提供一台干净 Windows 虚拟机/测试账户；
- 是否接受以“受限 PATH smoke + 开发机完整 GUI 验收”替代干净环境验收；
- 若不接受，R4 保持 BLOCKED，最终评级不能给 A。

## 4. 结论

R4 **BLOCKED**。这是本轮唯一无法通过代码或本机测试消除的发行门槛；不得用开发机启动成功冒充干净环境通过。
