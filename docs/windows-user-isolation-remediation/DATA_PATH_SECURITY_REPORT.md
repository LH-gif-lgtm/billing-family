# 数据路径安全报告（V1.0）

- 日期：2026-11-03
- 结论：程序安装位置不再决定数据位置；所有持久数据固定在每用户 `%LOCALAPPDATA%\Billing`，越界配置失败关闭。

---

## 1. 生产路径布局（唯一）

```
%LOCALAPPDATA%\Billing\
├── data\        billing.db / -wal / -shm / .billing.lock
├── backup\      备份快照
├── export\      CSV/XLSX 导出
├── logs\        application / error / audit
├── temp\        写探针、JNA 本地库（jna.tmpdir）
├── config\      app.properties（本用户私有）
└── metadata\    迁移辅助
```

禁止作为默认数据目录：程序安装目录、Program Files、ProgramData、`C:\Users\Public`、
桌面公共目录、公共共享目录、网络共享。未发现任何 `ProgramData`/注册表写入。

## 2. data.dir 处理

| 输入 | 行为 |
| --- | --- |
| 空（默认） | `<userRoot>\data` |
| 绝对路径在 `userRoot` 内 | 接受（备份/导出/日志仍固定在 userRoot 下） |
| 相对路径 | 相对 `userRoot` 解析后再校验 |
| 指向 `userRoot` 之外 | `AppPathsException`，启动阻断，**不回退程序目录** |
| 指向保留目录（backup/export/logs/temp/config/metadata） | 拒绝 |
| 目录是 reparse point / 真实路径越界 | 启动守卫拒绝 |
| `LOCALAPPDATA` 缺失/非绝对 | 拒绝，不退回 `user.home` |

来源清点：`app.properties`（唯一配置入口）；JVM 系统属性/环境变量/命令行参数均
**不**能覆盖数据目录；测试通过 `resolveForUser(local, install)` 显式注入，
`AppPaths.resolve(install, fallback)` 两参入口仅供旧测试夹具（`enforcedUserRoot=false`），
生产入口只有 `resolve()`。

## 3. 各数据类别现状

| 类别 | 位置 | 隔离 |
| --- | --- | --- |
| SQLite 主库/WAL/SHM/journal | `<userRoot>\data` | 每用户；启动守卫整树 ACL；打开后复检 |
| 单实例锁 | `<dataDir>\.billing.lock` | 每用户；不同 SID 无共享锁文件 |
| 备份 | `<userRoot>\backup` | 每用户；恢复校验 owner + 内部标记 |
| 导出 CSV/XLSX | `<userRoot>\export` | 固定私有目录；无用户自选公共路径的代码路径 |
| 日志 | `<userRoot>\logs` | 每用户；无金额/备注级敏感内容 |
| 配置 | `<userRoot>\config` | 每用户；共享安装目录中的 config 不再被读取 |
| 临时文件 | `<userRoot>\temp` | 空探针 + JNA 本地库；无账本内容 |
| 打印/PDF | 系统打印对话框 | 用户选择落盘位置；应用不代选公共目录 |

## 4. 旧布局兼容

- `AppPaths.legacyDatabase()`：检测 `<installDir>\data\billing.db`；存在且新库不存在时，
  GUI/CLI 阻断并提示受控迁移，**绝不静默新建空库**。
- 旧 `config/app.properties`（程序目录内）不再被读取；其中历史 `data.dir` 不生效。
- 迁移流程见 `LEGACY_DATA_MIGRATION_REPORT.md`。

## 5. 验证

| 验证 | 结果 |
| --- | --- |
| `AppPathsProductionTest`（4 例） | 生产布局/data.dir 越界拒绝/保留目录拒绝/旧库检测 |
| `WindowsIsolationGuardTest`（9 例） | 守卫判定分支全负例 |
| 干净候选冒烟（程序目录 = 共享可写 `%TEMP%`） | 程序目录 0 数据文件；DB/备份/日志/配置/JNA 全部在测试用户根 |
| `AppLaunchTest`（2 例） | 真实 exe 启动链：`LOCALAPPDATA` 注入私有根 → 建库 → 干净退出 |
