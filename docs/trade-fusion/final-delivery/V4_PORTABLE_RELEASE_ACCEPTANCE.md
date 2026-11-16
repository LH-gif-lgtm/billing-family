# V4.9 V4 Windows ZIP 便携发行候选验收（Temurin runtime）

- 日期：2026-11-16；性质：隔离发行候选验收，**不是正式发行批准**
- 结论：**PORTABLE_DEPLOYMENT_VERIFIED**；内嵌运行时已从 Oracle JDK 切换为 **Eclipse Temurin 21.0.13+9（GPLv2+CE）**
- 边界：`FINAL_RELEASE = PENDING_USER_APPROVAL`；未访问真实账本/用户数据目录

## 1. 源码与工具链

| 项 | 值 |
|---|---|
| 分支 / 载荷源码提交 | `feature/trade-fusion-p4-r1-closure` / `024cce30ab6aeba4efd5b223a989f3e793a1ba55`（此后仅文档/证据/构建脚本提交；`billing.jar` 仍为 `92e3a831…`，主源码未变） |
| JDK 供应方 | **Eclipse Adoptium / Temurin**（`java.vendor=Eclipse Adoptium`） |
| JDK 版本 | 21.0.13+9 LTS（`jdk-21.0.13+9`） |
| Temurin 安装包 | `OpenJDK21U-jdk_x64_windows_hotspot_21.0.13_9.zip` |
| 安装包 SHA-256 | `a4dbaa05fca4bd89d84584e58c459bd732efebb1722af80ab13c6516832004f9`（与 Adoptium API 公布值一致） |
| jpackage | 21.0.13 |
| 构建时间 | 2026-11-16 22:14 |

## 2. 载荷

| 项 | 值 |
|---|---|
| ZIP | `build/r12-portable/BillingRC-2.1.0-portable.zip` |
| bytes | 75,607,065 |
| SHA-256 | `21386f6b0c57ac508caf7ea61e9e06afca78924d2a42ee45166af3c0fe3d1ea6` |
| entries | 201 |
| 可重现 | **连续两次 ZIP 构建 + 重新运行 jpackage 后再构建，三次 SHA-256 完全一致**（Build-RcPortable 归档前统一时间戳，修复跨 app-image 重建的 ZIP 漂移） |
| billing.jar SHA-256 | `92e3a83154c2f08e1b3053309eb30742ce4ba6d58df74c03b4b42336f0a1cd6e`（与旧候选一致；主源码未变） |
| app/lib | 32/32，与运行时依赖清单一致；无多余/缺失 |
| 运行时版本 | 21.0.13；`jvm.dll` VersionInfo `CompanyName=Eclipse Adoptium` |
| 声明文件 | `THIRD_PARTY_NOTICES.md` 随 ZIP（含许可文本/NOTICE，运行时供应商已更新） |

## 3. 双部署验收（`Test-RcPortableAcceptance.ps1`）

- `result=PORTABLE_DEPLOYMENT_VERIFIED`
- A/B 双部署隔离数据根；替换/登录/统计/备份/导出；
- `A.exportResult=EXPORT_OK rows=144 ... bom=true header=true`；
- 损坏实时库：exit 2、文件保留、恢复后 145 账单；
- 坏 `data.dir`（越界）：exit 5，无回退；
- **`realLedgerMetadataUnchanged=True`**；
- 证据：`evidence/v4-release/PORTABLE_ACCEPTANCE.txt`、`v4-portable-accept-temurin.log`。

## 4. 许可证状态

- 依赖 32/32 许可可解析、0 禁止项（与 V3.4.1 相同）；
- 运行时 **OK**：Eclipse Adoptium Temurin 21.0.13（GPLv2+CE 路径，再分发清晰）；
- 唯一 `REVIEW_REQUIRED`：13 个 PNG 素材来源待所有者确认（`ASSET_PROVENANCE.md`，Q7）；
- `THIRD_PARTY_NOTICES.md` 已按新运行时重新生成并随 ZIP。

## 5. 未完成/披露

| 项 | 状态 |
|---|---|
| MSI 安装生命周期 | 暂缓（用户决定 MSI 非必选；无 WiX） |
| 真实第二 Windows 用户/实机 DPI | EXECUTION_BLOCKED（无第二交互账户） |
| 现代 19 数据集 UI 进入正式产品 | 未接入（dev-only，Gate 0/B1 边界） |
| 智能库存 6 数据集正式输入 | NOT_IMPLEMENTED（正式读模型缺失） |
| 正式发行 | 未批准（`FINAL_RELEASE=PENDING_USER_APPROVAL`） |
| 真实账本/MDB | 未访问；`FORMAL_USER_DATA_NOT_CONNECTED` |

## 6. 复现命令

```powershell
powershell -File tools/release/Fetch-Temurin21.ps1            # 官方 API + SHA-256 校验
$env:JAVA_HOME = "<repo>\build\temurin\temurin-21\jdk-21.0.13+9"
powershell -File tools/release/Build-RcCandidate.ps1 -SkipTests
powershell -File tools/release/Build-RcPortable.ps1           # 执行两次比对 SHA-256
powershell -File tools/release/Test-RcPortableAcceptance.ps1
node tools/security/LicenseAudit.mjs --runtime-release build/r12-rc/app-image/BillingRC/runtime/release --runtime-java build/r12-rc/app-image/BillingRC/runtime/bin/java.exe --zip build/r12-portable/BillingRC-2.1.0-portable.zip --write-notices docs/trade-fusion/final-delivery/THIRD_PARTY_NOTICES.md
```
