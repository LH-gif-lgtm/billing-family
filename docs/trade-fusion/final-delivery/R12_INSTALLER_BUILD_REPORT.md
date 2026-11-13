# R12-07h MSI 构建与载荷验证报告

日期：2026-11-13
状态：`INSTALLER_BUILT` + `INSTALLER_PAYLOAD_VERIFIED`；`INSTALL_LIFECYCLE_VERIFIED` 仍 **NOT_VERIFIED**
（per-machine MSI 安装/升级/卸载需要管理员或独立测试用户/VM）。

## 工具链

| 项 | 值 |
|---|---|
| JDK/jpackage | 21.0.11 |
| WiX | 3.14.1（本地 ZIP 解压，非全局安装） |
| WiX ZIP | `build/tools/wix314-binaries.zip`，SHA-256 `6ac824e1642d6f7277d0ed7ea09411a508f6116ba6fae0aa5f2c7daa2ff43d31` |
| candle/light | `build/tools/wix314/candle.exe` / `light.exe`；`candle -?` 版本 3.14.1.8722 |
| 构建脚本 | `tools/release/Build-RcInstaller.ps1`（自动发现本地 WiX） |

## 产物

```text
build/r12-installer/Billing-2.1.0.msi
bytes=76111461
sha256=e8184a02715d2eb1180cbff9069503564ad5adfe43964a9d56894abeceea3854
ProductName=Billing
ProductVersion=2.1.0
Manufacturer=Billing
ProductCode={F7EBFD47-8636-39FB-8DF0-68344821AEBA}
UpgradeCode={75453E03-80E2-4682-96C3-66652429C9B9}
ALLUSERS=1
INSTALLDIR=ProgramFiles64Folder\Billing
signature=NotSigned
result=INSTALLER_PACKAGE_VERIFIED
```

`--win-upgrade-uuid 75453E03-80E2-4682-96C3-66652429C9B9` 已固定在构建脚本；
后续版本升级复用同一 UpgradeCode，否则每个构建会生成不同代码、无法识别为升级。

## 为什么是 per-machine

jpackage 的 per-user MSI 默认安装到 `%LOCALAPPDATA%\Billing`，与应用的账本根目录
`%LOCALAPPDATA%\Billing` 冲突；尝试自定义 `--install-dir Programs\Billing` 时
WiX light 以 ICE64 拒绝（用户配置目录未列入 RemoveFile）。因此采用 per-machine：
`Program Files\Billing`，用户数据仍在各自 `%LOCALAPPDATA%\Billing`，避免程序/账本混放。
安装需要管理员；不是自动提权，安装动作留给用户在受控环境执行。

## 载荷验证（未安装系统）

```powershell
powershell -File tools/release/Test-RcInstallerPayload.ps1 -StartGui
```

结果：
- `msiexec /a`（administrative extraction）exit 0，仅写 `build/r12-installer-payload`；
- 载荷 `app/billing.jar` SHA-256 = `f97d886b…5d51`，与 `build/r12-rc` 候选一致；
- `app/lib` 32 个 jar；`runtime/bin/server/jvm.dll` 存在；
- 提取的 `Billing.exe` 在 ACL 沙箱中启动，窗口“家庭成员登录”，可关闭；
- `result=INSTALLER_PAYLOAD_VERIFIED`。

## 便携 ZIP（无管理员安装路径）

```powershell
powershell -File tools/release/Build-RcPortable.ps1
```

```text
build/r12-portable/BillingRC-2.1.0-portable.zip
bytes=74,686,778
sha256=8f44bbb2…47bc
entries=187
result=PORTABLE_ARCHIVE_BUILT
```

解压后 `BillingRC/app/billing.jar` 哈希与候选一致；在 ACL 沙箱中从解压目录启动
`BillingRC.exe`，窗口“家庭成员登录”出现。ZIP 内含 `USER_GUIDE.md`；不需要管理员。

## 未验证

- 真实 MSI 新装、重复安装、首次登录、升级、升级失败回滚、卸载保留、重装、多用户、并行。
- MSI 未签名；正式发行前需要代码签名证书（当前无证书，不伪造）。
- 安装需要管理员；未自动提权，未在当前真实用户配置上安装。

## 升级身份元数据（不安装）

为验证升级识别，另构建 2.1.1 到 `build/r12-installer-211`：

```text
Billing-2.1.1.msi sha256=efb2a54cb18a4788c8657090553757e64ed22f4df0a81f730ce9b6ffa9a5e4f1
ProductVersion=2.1.1
ProductCode={9FF2A917-FD6F-3246-85BB-928B8E74DE8B}
UpgradeCode={75453E03-80E2-4682-96C3-66652429C9B9}
result=INSTALLER_PACKAGE_VERIFIED
```

2.1.0 与 2.1.1 的 UpgradeCode 相同、ProductCode 不同，符合 MSI 升级识别要求；
2.1.1 的 `Upgrade` 表含同 UpgradeCode 的上下界记录（Attributes 257/1）。
真实升级安装/失败回滚仍未执行，`INSTALL_LIFECYCLE_VERIFIED` 仍 NOT_VERIFIED。

## 证据

`evidence/r12-install/INSTALLER_STATUS.txt`、`INSTALLER_VERIFICATION.txt`、
`PAYLOAD_VERIFICATION.txt`。
