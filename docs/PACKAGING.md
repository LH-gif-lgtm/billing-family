# 打包与发布说明（阶段 17）

> 面向"要把这个软件装到另一台电脑上"的人。整个过程只有一步：**拷贝文件夹**。

---

## 1. 怎么打包

```bat
cd <项目目录>
tools\package\package.bat
```

> 当前第五阶段已把依赖复制限定为 `-DincludeScope=runtime`，并在脚本中拒绝 junit/opentest4j/apiguardian 泄漏。以下为阶段 17 的历史说明，版本表已同步到 2.1.0 基线。

脚本会依次做六件事（每一步失败都会明确报错并停止，绝不产出残缺的包）：

| 步骤 | 动作 | 失败时的表现 |
| --- | --- | --- |
| 1 | 检查 `%JAVA_HOME%\bin\jpackage.exe` 与 `jlink.exe` 是否存在 | 明确提示"需要 JDK 21（不是 JRE）" |
| 2 | `mvn clean package -DskipTests` + 复制依赖到 `target\app` | 打印 Maven 的错误 |
| 3 | `jlink` 生成精简运行时（`target\runtime`） | 打印 jlink 的错误 |
| 4 | `jpackage --type app-image` 生成 `dist\Billing\Billing.exe` | 打印 jpackage 的错误 |
| 5 | 创建便携目录（`data` / `backup` / `export` / `logs` / `config`） | — |
| 6 | 打印产物位置与用法 | — |

**为什么用 `--type app-image` 而不是安装程序**：安装程序（`.msi`）需要 WiX 工具链，而本项目的定位是"拷到哪都能用的家庭账本"。`app-image` 产出的是一个自带运行时的文件夹，目标机器**不需要装 JDK，也不需要联网**。

**一个踩过的坑**：`package.bat` 刻意写成**纯 ASCII**。cmd.exe 按控制台代码页（中文 Windows 是 GBK）解析批处理文件，UTF-8 的中文注释会把脚本本身弄坏（注释里的文字被当成命令执行）。这是批处理的固有限制，不是风格选择。

---

## 2. 产物结构

```
dist\Billing\
├── Billing.exe          启动器（双击即可，找不到 java 也没关系）
├── app\                 程序与依赖（billing.jar + sqlite-jdbc + poi + jackson + logback…）
├── runtime\             精简运行时（jlink 产物，约 70 MB）
├── data\                账本数据（首次运行时自动建库）
├── backup\              备份（每天首次启动自动生成一份）
├── export\              导出的 CSV / Excel
├── logs\                application.log / error.log / audit.log
└── config\              app.properties（数据位置等可覆盖配置）
```

体积约 **94 MB**（2.1.0 候选包实测），其中大部分是运行时。

---

## 3. 安装到另一台电脑（换机）

1. 把整个 `Billing` 文件夹拷过去（U 盘、移动硬盘、局域网共享都行）；
2. 双击 `Billing.exe`。

**如果要带走已有账本**：把旧机器 `Billing\data` 里的 `billing.db` 拷到新机器的 `Billing\data\` 即可
（`logs` / `backup` / `config` 都会自动重建）。

**如果程序目录不可写**（例如放在只读的共享目录、或 Program Files 下）：
程序会**明确弹窗告知**并回退到 `%LOCALAPPDATA%\Billing\data`，状态栏也会长期显示数据位置——
**绝不静默切换**（G-39）。

---

## 4. 发布验收记录（2026-09-24 实测）

| 验收项 | 方式 | 结果 |
| --- | --- | --- |
| **免 JDK 运行** | 清空 `JAVA_HOME`、把 `PATH` 限制为 `C:\Windows\System32`（即找不到任何 java），运行 `Billing.exe` | ✅ 正常启动：建库、迁移、体检、自动备份、主窗口显示 |
| **断网可用** | 结构性保证：架构测试 T-Arch-05 禁止任何网络代码（`java.net.http` / `HttpClient` / `Socket` / `http(s)://` 等），且运行时不包含 `java.net.http` 模块 | ✅ 构建期强制 |
| **换机运行** | 把打包目录拷到另一个位置，并放入一个已有账本（`billing.db`） | ✅ 识别为 schema v1、正常打开并自动备份 |
| **便携性** | 全部状态都在程序目录内，无注册表、无系统目录写入 | ✅ |
| **降级拒绝** | 先升级（v0→v1），构造更高版本号的库 | ✅ `MigratorTest` 覆盖：拒绝启动并提示"该数据由更新版本创建" |
| **升级路径** | 空库 → v1 自动建库；`Migrator` 记录脚本指纹与结构指纹 | ✅ 每次启动都校验（`check --full` 实测"结构指纹一致"） |
| **日志干净** | 打包产物运行后检查 `logs\error.log` | ✅ 0 字节 |

### 已知事项（不影响使用）

| 现象 | 说明 | 处理 |
| --- | --- | --- |
| 控制台出现 `警告: Unsupported JavaFX configuration: classes were loaded from 'unnamed module'` | JavaFX 以 classpath（非 module-path）方式加载时的提示。功能完全正常；**双击启动的用户看不到**（GUI 程序没有控制台窗口） | 若将来要消除它，需要把 JavaFX 也做成 jlink 模块并改用 `--module-path`；目前不值得为此改动打包链路 |
| 首次启动比之后慢一点 | 首次要建库、写入 66 条分类种子、生成第一份备份 | 正常，约 1~2 秒 |
| 打包目录 94 MB（2.1.0 候选） | 运行时占大头 | 可接受；便携优先于体积 |

---

## 5. 卸载

删掉整个文件夹。数据在 `data\` 里，备份在 `backup\` 里——**删之前请先确认备份已经拷走**。

如果曾经发生过"数据目录回退"，请一并检查 `%LOCALAPPDATA%\Billing\`（状态栏的"数据位置"会写明真实位置）。

---

## 6. 版本与依赖（打包时冻结）

| 组件 | 版本 |
| --- | --- |
| Java | 21（LTS） |
| JavaFX | 21.0.12 |
| SQLite JDBC | 3.53.4.0 |
| Apache POI | 5.4.1 |
| Jackson | 2.18.11 |
| Logback | 1.5.34 |
| 数据库结构 | v2（20 表 / 34 索引 / 8 触发器 / 2 视图；V1 冻结脚本未改） |

依赖版本在 `pom.xml` 里固定（阶段 2 起），打包产物因此是可复现的：同样的源码与同样的 JDK 会产出同样的目录结构。
