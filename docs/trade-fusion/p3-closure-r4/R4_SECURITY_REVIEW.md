# R4_SECURITY_REVIEW

- 范围：R4 只读审计、staging ETL、附件复制、备份/恢复
- 结论：**PASS（受控审计范围内）**；不等于生产安全
- Mimosa deep scan：`scan-2026-11-06T14-49-39.524Z-cf29d0f57662`
- seal：`sha256:f66bbf9b1fedde4ba17166cf0fde1c5856803555be3ecc71144b09a29e947ff4`
- findings：0；依赖 13 包 0 命中

## 1. 保护

| 资产 | 措施 | 结果 |
|---|---|---|
| 6 个正式账本/发行物 | 只读 SHA-256 | 6/6 一致 |
| 112 个旧原件 | 临时副本、副本哈希=原件 | 112/112 一致 |
| 31 个根日志 | 基线/结束比较 | 31/31 一致 |
| R3 交付/证据 | 基线/结束比较 | 146/146 一致 |
| 旧 MDB/MJP | 不写、不修复、不压缩 | 未写 |
| 生产库 | 不连接 | 未连接 |
| 远程 Git | 不 push | 未 push |

## 2. 凭据

- Access 密码只在内存恢复/使用，未打印/落盘/Git。
- 未读取 PIN、用户密码、密钥。
- 附件复制只复制业务模板/版式，不含凭据。

## 3. 数据面

- ADO `Mode=Read`；临时副本在 `%TEMP%`。
- staging 只写 `target/r4-staging*`；路径含 `staging`。
- 备份/恢复只对 staging 文件；未碰生产。
- 48 个附件复制到 staging，SHA 校验；无业务关联。

## 4. SQL/代码

- ETL 使用固定 INSERT 白名单；表名不来自输入。
- 来源读取 SQL 固定；无字符串拼接。
- 金额/数量用 Decimal/整数 scaled；无 float。
- 单事务、幂等、回滚、并发锁均有测试。
- 开发期 hook 曾拦截动态 SQL；最终扫描 0 命中。

## 5. 残余风险

| 风险 | 状态 |
|---|---|
| Python 参考实现未接产品权限 | OPEN |
| 明文业务 CSV 在仓库目录 | 需控制访问 |
| 生产备份/恢复未演练 | NOT_VERIFIED |
| 磁盘满/强杀未测 | NOT_VERIFIED |
| 静态扫描非运行时 | 已知 |

## 6. 结论

```text
受保护资产：PASS
旧原件只读：PASS
凭据不落盘：PASS
staging 隔离：PASS
Mimosa 0 命中：PASS（非绝对保证）
生产安全：NOT_VERIFIED
```
