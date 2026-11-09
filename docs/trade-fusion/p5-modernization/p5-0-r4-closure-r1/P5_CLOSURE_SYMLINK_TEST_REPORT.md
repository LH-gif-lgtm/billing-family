# Windows 符号链接专项

在当前 Windows、隔离临时 SQLite 上实际运行 `BackupPathMigrationReconciliationTest`，没有提权或修改系统设置。

| 用例 | 目的 | 本机结果 |
|---|---|---|
| `t12InternalSymbolicLinkWithMatchingShaIsRejected` | 备份目录内目标即使内容哈希一致，也不得通过符号链接接纳或改写路径 | SKIPPED / NOT_VERIFIED |
| `t12ExternalSymbolicLinkWithMatchingShaIsRejected` | 不得跟随指向备份目录外的符号链接，即便内容哈希一致 | SKIPPED / NOT_VERIFIED |

两项均停在夹具创建真链接，`java.nio.file.FileSystemException`：客户端没有所需的特权。原有断言和 skip 条件均未修改，未用普通文件代替。开发者模式没有查到启用值。可在已具备符号链接权限的独立 Windows CI 或测试主机运行这两个原用例并归档 XML；本轮未 push，也未申请提升权限。在可信实跑前本门禁不通过。
