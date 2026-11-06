# P3C-P7 安全与数据保护复核

- 日期：2026-11-06
- 扫描（本轮最终，提交后复核）：
- `scan-2026-11-06T04-16-45.174Z-717d837e42d1`，seal `sha256:9f8779e8724d3c0a6a937f93f36da887cf599e3625c3c77e20d7a519a808917b`，findings 0，依赖受影响包 0；
- `scan-2026-11-06T04-14-47.897Z-a99f553027a6`，seal `sha256:729e9245fec5201e2f7264b7161bda2c9cb61e3b1c97cef36fe9d5722d6bccc8`，findings 0；
- `scan-2026-11-06T04-11-40.411Z-2aa23b3de9e9`，seal `sha256:2013edea72b512382910292b9a67f5d05fc0eab3618c9e1d79d9bdadeeab4e01`，findings 0。

提交钩子返回 `scanner_enobufs`，未把钩子结果当作通过；以上为独立完整扫描。
- 结论：**PASS（本轮只读审计）**；0 findings 不等于项目绝对安全。

## 1. 受保护资产

| 资产 | SHA-256 | 状态 |
|---|---|---|
| `data/billing.db` | `c00d90654b99fe554d7622395f654b1ba0b983fbe5c076a0478e7bf63ea9d5ae` | 未变 |
| `dist/Billing/data/billing.db` | `dffde84c9e756813eefaee1e156354e813ce77c9c32655db247363e97bf54be3` | 未变 |
| `dist/Billing/app/billing.jar` | `a10e614836ff4271b35b1d8e220648135338aec61e7fd7024330bdc51edc8f3b` | 未变 |
| `release-personal/Billing/app/billing.jar` | `124fb674a050c69525355017e42b51820b33f164a7af784eb7d4b7527ee2cb8c` | 未变 |
| `dist/Billing/Billing.exe` | `91278cf485faa282b419a3a6664b1fd1a237b4578129c6870ec88ea6ae27c053` | 未变 |
| `release-personal/Billing/Billing.exe` | `0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91` | 未变 |
| 旧原件 | 112/112 manifest 一致 | 未变 |
| 根 `logs/` | 31 文件；关键哈希未变 | 未写 |

## 2. 旧数据库读取安全

- 原始 MDB 只读：仅复制到临时目录，未对原件打开写连接；
- 临时副本使用 `Mode=Read` ADO；
- 数据库密码由临时副本首部内存恢复，**未写入报告、CSV、日志或 Git**；
- 未执行 Access repair/compact/save；
- 原件哈希在操作前后一致（112/112）。

## 3. 代码/SQL 安全

- 本轮未修改会计核心、Schema 或生产配置；
- 任何 SQL 查询均为只读 SELECT；未执行 INSERT/UPDATE/DELETE/DROP/TRUNCATE；
- 旧 MDB 查询使用只读连接；
- 未 push 远程。

## 4. 风险/未覆盖

- Mimosa 不覆盖旧 MDB 二进制/密码安全；
- 旧系统密码恢复工具仅用于授权副本；
- 旧数据含客户/供应商名称，报告只引用聚合/少量样本，不外传；
- 真实账套迁移尚未执行，不能以本轮审计替代迁移演练。
