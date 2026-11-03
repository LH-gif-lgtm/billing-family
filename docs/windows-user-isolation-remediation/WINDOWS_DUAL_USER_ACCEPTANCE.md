# Windows 双用户验收（V1.0）

- 日期：2026-11-03
- 结论：**BLOCKED**——真实双 Windows 标准用户登录测试未能执行；按任务规则最终隔离评级最高 **PARTIAL**。

---

## 1. 验收要求

使用两个真实 Windows 标准账户 A/B，各自创建账本并完成 15 步互斥访问矩阵
（A 只见 A 数据、B 读 A 的 DB/备份/导出必须 ACCESS DENIED、同时运行、互不影响、
重启后一致），并提交双方 SID、数据目录、ACL 输出、拒绝证据、UUID、对账与截图。

## 2. 账户状态（实测）

| 账户 | 状态 | 证据 |
| --- | --- | --- |
| `DESKTOP-NCVDQNT\L.L`（当前） | 管理员，SID `S-1-5-21-2713600493-2359823537-1978580923-1001` | `whoami` / `WindowsIdentity` |
| `CodexSandboxOffline` | 标准用户，Enabled=True，LastLogon 2026-11-01 | `Get-LocalUser` |
| `CodexSandboxOnline` | 标准用户，Enabled=True | `Get-LocalUser` |

## 3. 为什么 BLOCKED

- 两个沙箱标准账户的**密码不可用**；
- 任务纪律明确：不重置任何 Windows 用户密码、不通过管理员权限绕过测试、
  不得用两个 JVM/线程/应用级账号模拟成真实 Windows 用户隔离 PASS；
- 因此无法以 B 的真实安全令牌执行“读 A 的 DB/备份/导出 → ACCESS DENIED”的登录级验收。

本轮**没有**：重置/猜测密码、创建新账户、修改组策略、修改 ACL。

## 4. 已完成的替代验证（不能替代双用户 PASS，如实列明）

| 验证 | 级别 | 证据 |
| --- | --- | --- |
| NTFS DACL 授权判定 | ACL 层（授权即事实） | 私有根只含当前用户/SYSTEM/Administrators；`%TEMP%` 广 ACL 被守卫真实拒绝并报出越权 SID |
| 真实 JNA/NTFS 守卫集成 | 本机真实文件系统 | `WindowsSecurityIntegrationTest` 3 例 PASS |
| 每用户路径解析 | 代码 + 冒烟 | 程序在共享可写 `%TEMP%` 时数据仍落私有用户根，程序目录 0 数据文件 |
| 跨用户备份恢复拒绝 | 应用层（合成 SID） | `RestoreOwnershipIsolationTest`：owner_sid 不匹配在写任何快照前拒绝 |
| 不同 SID 同时运行 | 代码层 | 锁按每用户数据根；无全局锁（`SINGLE_INSTANCE_ISOLATION_REPORT`） |
| GUI 双账户交互 | — | 未执行（BLOCKED） |

## 5. 解除 BLOCKED 的条件

提供两个可登录标准账户的凭据（或明确授权创建一次性测试账户并在验收后删除），
即可执行第 1 节的 15 步矩阵并出具双用户 PASS/PARTIAL 结论。当前评级不因补测
自动升级；届时需以实测结果重新出具本文件。

## 6. 对最终评级的影响

按任务规则“真实双用户环境不可用，最终评级最高为 PARTIAL”——本项适用，
**最终评级不得为 PASS**，详见 `FINAL_SECURITY_ACCEPTANCE.md`。
