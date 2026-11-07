# R5_WINDOWS_SECURITY_REPORT

- 当前 Windows 用户：`DESKTOP-NCVDQNT\L.L`
- 当前 SID：`S-1-5-21-2713600493-2359823537-1978580923-1001`
- 结论：**应用代码具备 SID/ACL 校验能力；不同 SID/ACL 实测 NOT_VERIFIED**

## 1. 代码事实

- `AppPaths` 从 `%LOCALAPPDATA%\Billing` 解析用户数据根；不同 Windows 用户路径不同。
- `JnaWindowsSecurity` 读取当前进程 SID、文件 owner SID、DACL。
- `OwnershipPolicy` 要求账本 owner SID 匹配；首次初始化缺 SID 则拒绝。
- `WindowsIsolationGuard` 要求数据根位于用户 `%LOCALAPPDATA%`，owner 只能是当前用户/SYSTEM/Administrators。
- 应用操作员与 Windows SID 是两层身份。

## 2. 当前环境

```text
target/r5-rehearsal ACL 继承：
  NT AUTHORITY\SYSTEM:(F)
  BUILTIN\Administrators:(F)
  DESKTOP-NCVDQNT\L.L:(F)
  其他沙箱 SID:(M)
```

- 未修改 ACL。
- 未登录其他 Windows 用户。
- 未创建/复制真实用户账本。

## 3. 未验证

| 项 | 状态 |
|---|---|
| 不同 Windows SID 数据目录分离 | NOT_VERIFIED |
| 跨用户 ACL 拒绝 | NOT_VERIFIED |
| 安装目录/备份目录权限 | NOT_VERIFIED |
| 应用操作员 vs Windows SID | NOT_VERIFIED（无贸易 UI 迁移入口） |
| 恢复后 SID 归属 | NOT_VERIFIED |
| 升级不覆盖其他用户数据 | NOT_VERIFIED |

## 4. 结论

```text
代码设计：PARTIAL（有 SID/ACL 校验）
实测隔离：NOT_VERIFIED
生产 Windows 验收：BLOCKED
```

不得用 `user.name` 字符串代替 SID 判断；本轮未做此替代。
