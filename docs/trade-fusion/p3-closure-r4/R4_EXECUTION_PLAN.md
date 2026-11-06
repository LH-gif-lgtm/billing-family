# R4_EXECUTION_PLAN

| 阶段 | 内容 | 状态 |
|---|---|---|
| P0 | 基线、保护资产、Schema、测试 | **PASS** |
| R4-A | 账套身份、主数据匹配 | **PARTIAL/BLOCKED**（23/25 UNKNOWN/CONFLICT） |
| R4-B | 付款缺失调查 | **BLOCKED**（25 D+G；23 6 笔可恢复） |
| R4-C | AR/AP/FIFO 分配 | **PARTIAL**（25 AR 27,685；25 AP 330,478.70；23 净额 0） |
| R4-D | 48 附件 | **PARTIAL**（48 登记；0 业务附件） |
| R4-E | 会计/税务 | **BLOCKED**（制度/税率/核定未确认） |
| R4-F | 迁移/备份/恢复/故障 | **PASS（staging）/NOT_VERIFIED（生产）** |
| FINAL | 验收与提交 | 进行中 |

## 执行约束

```text
不改真实账本
不改旧 MDB/MJP/附件
不合并 23/25
不补造付款/期初
不改 V12
不 push
```

## 交付

`docs/trade-fusion/p3-closure-r4/` 39 个正式文件 + `R4_EVIDENCE/` 脚本/日志/证据。
