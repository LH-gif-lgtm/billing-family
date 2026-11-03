# 启动脚本与可清理文件审计

日期：2026-11-03
结论：**发布版启动器 `Billing.exe` 是最新候选；根目录两个 `.bat` 是开发启动器，不是发布启动器。未删除任何文件。**

## 1. 启动脚本现状

### 1.1 发布版启动器（正确）

最终候选：

```
%TEMP%\Billing-2.1.0-Final-909a2dc\Billing\Billing.exe
```

- `Billing.exe` SHA-256：`0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91`
- `app\billing.jar` SHA-256：`fff521697b0e8d0ed8a8153f0856bb24aac1d1a87e56d7c32fe666993569994d`
- Manifest：`Main-Class: com.billing.Launcher`，`Implementation-Version: 2.1.0`
- 自带 jlink 运行时，无需 JDK/Maven。
- 受限 PATH、无 `JAVA_HOME`、中文+空格路径启动 smoke 通过。

**普通用户只需双击这个 `Billing.exe`。**

### 1.2 根目录 `.bat`（开发启动器，不是发布启动器）

| 文件 | SHA-256 | 用途 |
| --- | --- | --- |
| `启动Billing.bat` | `63546cdb…5e2b` | 调用 `tools/launch/Start-Billing.ps1` |
| `打开记账.bat` | `63546cdb…5e2b` | 与上一文件完全相同 |

两者都：

- 需要 JDK 21 + Maven；
- 先构建当前源码，再启动；
- 默认以 `dist\Billing\Billing.exe` 作为数据锚点；
- 不随发布包提供，不是最终候选启动器；
- 没有 README 旧版所说的 `1/2/3/4` 菜单。

`tools/launch/Start-Billing.ps1` 的实际参数：

- `--check`：只检查工具链与路径；
- `--prepare-only`：只构建并准备运行参数；
- `--source`：使用项目根目录配置/数据（警告：不是便携账本）；
- `--packaged`：启动已有 `dist\Billing\Billing.exe`（旧发布包，不是当前候选）。

**结论：根目录 `.bat` 不是最新发布启动器；请勿把它们复制给家庭用户。README 已按实际行为修正。**

### 1.3 打包脚本

`tools/package/package.bat`：

- 从 `target\classes\billing-version.properties` 读取版本，未硬编码 2.1.0；
- 运行 `mvn clean package`、复制依赖、jlink、jpackage；
- 会重建 `dist\Billing`，并保留/恢复 data/backup/config/export/logs；
- 当前不应在未授权的情况下运行，因为它会覆盖正式 dist。

## 2. 可清理文件清单

> 以下只是审计建议，**本次没有删除任何文件**。删除前请确认。

### 2.1 可安全删除（生成物/日志）

| 路径 | 大小 | 说明 |
| --- | --- | --- |
| 根目录 `build-*.log` | 约 13 MB / 25 个 | 历史构建日志，`.gitignore` 已忽略；不影响源码与候选 |
| `target\` | 约 111 MB | Maven 构建产物、测试报告；需要保留 Surefire 证据时先复制报告，否则可删，Maven 会重建 |
| `target\launch\` | 包含在 target 内 | 开发启动器每次生成的临时运行目录，可删 |

### 2.2 需要确认后删除

| 路径 | 大小 | 说明 |
| --- | --- | --- |
| 根目录 `backup\` | 约 2.4 MB / 6 个旧备份 | 历史演示/测试备份；不要当成用户正式备份删除，先确认内容 |
| `%TEMP%\Billing-2.1.0-*` 旧候选 | 每个 55–107 MB | 只保留 `Billing-2.1.0-Final-909a2dc`；其余旧候选可在确认后删除 |
| `%TEMP%\billing-*` 测试目录/克隆 | 数量多 | 包含测试账本、克隆、临时夹具；确认不再需要证据后删除 |
| `.rollback\` / `.learnings\` / `.commandcode\` / `.workbuddy\` | 0.8 MB / 33 KB 等 | 工具/代理状态，不是产品文件；是否删除由你决定 |
| `docs\操作手册.md` | 21 KB | V1 旧手册，已被 `docs\Billing_2.1.0_User_Manual.md` 取代；可归档或删除 |

### 2.3 建议保留

| 路径 | 原因 |
| --- | --- |
| `dist\Billing\` | 正式 Phase 4 发布包；不要删除或覆盖，除非你明确授权正式升级 |
| `docs\release-readiness\` | 最终验收、候选哈希、风险与决定证据 |
| `docs\phase5\tools\` | 历史 GUI 验收脚本，属于可追溯证据；不是运行依赖 |
| `docs\screenshots\` | 验收截图证据 |
| 根目录 `启动Billing.bat` / `打开记账.bat` | 开发启动器；如确认不再开发，可删除其中一个（两者完全相同），但不要删除 `tools\launch\Start-Billing.ps1` 前先确认 |
| `%TEMP%\Billing-2.1.0-Final-909a2dc` | 最终候选，必须保留到正式发布/替代候选确认 |

## 3. 推荐的最小清理

如果只想释放空间、不碰证据：

1. 删除根目录 `build-*.log`（约 13 MB）。
2. 保留 `target\surefire-reports`，删除 `target\` 其余（或整个 target，之后需要时重建）。
3. 保留最终候选 `Billing-2.1.0-Final-909a2dc`。
4. 其余旧候选/临时测试目录先列出，再逐个确认。

## 4. 不建议删除

- `dist\Billing`：正式发布包，且含历史账本数据。
- `docs\release-readiness`：最终交付证据。
- `docs\screenshots`：验收证据。
- 任何 `data\billing.db`、`backup\*.db`，除非确认是测试副本。
