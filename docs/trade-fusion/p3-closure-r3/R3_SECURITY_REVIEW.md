# R3_SECURITY_REVIEW

- 范围：R3 只读取证、staging ETL、文档
- 结论：**PASS（受控审计范围内）**；不等于生产安全或会计合规
- Mimosa deep scan：`scan-2026-11-06T11-46-26.503Z-9495b41d0923`
- seal：`sha256:cddcff75f46f7c522af10e70017f11a027b823804394fa54154dcd7d91d70ca8`
- `findingCount: 0`，依赖 13 包 0 命中

## 1. 资产保护

| 资产 | 措施 | 结果 |
|---|---|---|
| 6 个受保护账本/发行物 | 只读 SHA-256 前后比较 | 6/6 一致 |
| 112 个旧原件 | 只读复制；副本哈希=原件 | 112/112 一致 |
| 31 个根日志 | R3 开始快照，结束复核 | 未变 |
| 旧 MDB | 绝不写；不 Compact/Repair/Save | 未写 |
| 旧程序 | 不运行连接原件 | 未运行 |
| 生产账本 | 不连接 `%LOCALAPPDATA%`/`data`/`dist`/`release-personal` | 未连接 |
| 远程 Git | 不 push | 未 push |

## 2. 凭据

- Access 密码从文件头在内存恢复，只用于 `Connection.Open`。
- 不打印、不写日志、不写 CSV/报告、不写 Git。
- 临时副本使用后删除；未保留密码。
- 未读取/输出 PIN、用户密码、密钥。

## 3. 数据面

- ADO `Mode=Read`；临时副本在 `%TEMP%`。
- staging 只写 `target/r3-staging*`；`main()` 拒绝路径不含 `staging` 或落在受保护路径。
- sidecar 只记录来源主键/hash/目标 ID，不记录密码。
- 未把真实旧数据复制进 Git；CSV 只含业务字段（客户/供应商名称属必要业务证据）。

## 4. SQL/代码

- `etl_r3.py` 使用固定 `INSERT_DEFS` 白名单；表名不来自用户输入。
- 来源读取 SQL 为固定语句，无字符串拼接。
- 金额/数量用 Decimal/整数 scaled；无 float。
- 单事务；失败回滚；幂等唯一键。
- 安全扫描前，开发期 hook 曾拦截动态 SQL 写法；已改为固定语句，最终扫描 0 命中。

## 5. 残余风险

| 风险 | 说明 | 状态 |
|---|---|---|
| ADO/ACE 解析旧文件 | 旧 MDB 可能含畸形数据；只在副本 | 接受 |
| 明文业务 CSV | 客户/供应商名称、金额在文档目录 | 需用户控制仓库访问 |
| Python 参考实现 | 未做产品级权限/审计集成 | OPEN |
| 并发 | SQLite 单写者；生产多进程需设计 | OPEN |
| 生产回滚 | 未演练 | NOT_VERIFIED |
| 安全扫描边界 | 静态、非运行时；0 命中≠绝对安全 | 已知 |

## 6. 结论

```text
受保护资产：PASS
旧原件只读：PASS
凭据不落盘：PASS
staging 隔离：PASS
SQL 固定白名单：PASS
Mimosa 0 命中：PASS（非绝对保证）
生产安全：NOT_VERIFIED
```

不得把本报告表述为“项目绝对安全”或“会计/税务合规”。
