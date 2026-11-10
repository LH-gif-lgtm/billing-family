# R6-02：Windows 符号链接
**BLOCKED / ENVIRONMENT_NOT_AVAILABLE。** 原 T12-A/T12-B 重跑为 2 跳过；并非核心断言通过。
- 环境：Windows 11 家庭版中文版，Build 26100。当前令牌 `whoami /priv` 无 SeCreateSymbolicLinkPrivilege；AppModelUnlock 的开发者模式值不存在；未发现已授权、可用的替代 Windows VM / CI。没有改注册表、提权、系统策略或装置模拟链接。
- 临时目录调用真正的 `CreateSymbolicLinkW`：文件 flags 0/2、目录 flags 1/3 四次均未创建，GetLastError 全为 1314。未生成链接，不能执行链接读取、解析、失效及删除语义；已核验无残留并删除仅含两个合成目标的专用探测目录。
- 原 T12-A 将同 SHA 文件放在备份目录外，T12-B 放在目录内，均要求真实文件符号链接。进入核心验证后应拒绝重定位，保持数据库路径和元数据、链接本身与目标字节；`@TempDir` 管理隔离目录。未修改用例、未用硬链接或 junction 替代。
- 下一步：提供启用了 Developer Mode 或具有链接特权的**隔离 Windows 会话**。运行原两方法并提供 2/2、0 skip 的 XML；补文件/目录链接生命周期和清理日志。系统前提参见 [Microsoft CreateSymbolicLinkW](https://learn.microsoft.com/en-us/windows/win32/api/winbase/nf-winbase-createsymboliclinkw)。
