# R5_FINAL_ADMISSION_REPORT

- 起始 HEAD：`3b8eaa9cf3e2a99f482dec1f0a47d00d5c4eaae9`
- 分支：`feature/trade-fusion-r5-rehearsal`
- R5 本地提交：见最终回复；未 push
- Schema：V12，82 表，未改
- 最终状态：**REHEARSAL_VERIFIED（PARTIAL）/ PRODUCTION_BLOCKED**

## 1. 历史数据保全

```text
来源记录        10,444
正式迁移        10,437
只读历史保全         7
明确不适用           0
未处理               0
目标记录        24,361
```

- 7 条排除：3 张未审单 + 4 条明细，完整归档于 `R5_SEVEN_EXCLUDED_ARCHIVE.jsonl`，SHA `b851c15f...`，不产生库存/资金/往来/凭证。
- 目标血缘：19,988 条直接可追溯，4,373 条派生均有 generation_reason。
- 无来源业务记录：0。
- 附件：48 个模板/版式，0 个业务附件。

## 2. 账套与财务

### 23/25

```text
关系：UNKNOWN/CONFLICT
88 个 23 编码在 25 中都存在
仅 13 个同名同角色
商品仅 9/48 同名
```

未合并、未按编码承接期初。

### 25

```text
销售 498,177.50；收款 470,492.50；AR 差额 27,685.00
采购 330,478.70；付款 0；AP 差额 330,478.70
资金 451,627.00
库存 118 / 1,182.08
a_pay 0；10 个备份 0；104 笔 FC 18,865.50
```

### 23

```text
销售 465,215.40；收款 465,215.40；AR 225 未收 + 225 多收 = 0
采购 298,929.00；付款 2,164.50；AP 296,764.50
资金 475,683.90
库存 44 / 559.66
a_pay 6
```

## 3. 迁移彩排

```text
batch R3-20261107-162535
status COMPLETED
target 24,361
二次运行 0 新增 / 7,110 跳过
failure-at 100 0 业务行
真实 kill 0 业务行 / integrity ok / 重跑 24,361
```

备份/恢复 SHA：

```text
57e16aba90e90294c71109327c05906cefec85a158323e87f8bcd766d80c5e2b
```

恢复后 2,446 单据 / 3,404 行 / 880 收款 / 3,404 库存 / 74 余额。

## 4. 故障恢复

| 项 | 结果 |
|---|---|
| 真实进程终止 | PASS（staging） |
| SQLITE_FULL 模拟 | PASS |
| 真实文件系统满盘 | NOT_VERIFIED |
| WAL 主文件单独复制 | FAIL（丢已提交记录） |
| backup API | PASS |
| 数据库截断/损坏 | 检出 |
| 备份恢复 | PASS（staging） |
| 切换后新交易直接覆盖 | 会丢失 |
| 导出+简单重放 | PASS（模拟） |
| 断电/OS 崩溃 | NOT_VERIFIED |

## 5. Windows/安全

```text
当前 SID：S-1-5-21-2713600493-2359823537-1978580923-1001
不同 SID/ACL：NOT_VERIFIED
符号链接：NOT_VERIFIED（WinError 1314）
Mimosa：0 findings
seal：sha256:a3b3e1aebb47c90e5eafd39a4c24d3ed8fc255253b6029a4abb65abd907d7dc6
保护资产：364/364 哈希一致
Maven：1125 / 0 / 0 / 2
```

## 6. 准入状态

```text
STAGING_READY：YES
REHEARSAL_VERIFIED：PARTIAL
  - staging 技术彩排：PASS
  - 生产同构/Windows SID/ACL/符号链接：NOT_VERIFIED
  - 真实 FS 满盘/断电：NOT_VERIFIED
DATA_EVIDENCE_PARTIAL：YES
ACCOUNTING_POLICY_BLOCKED：YES
MIGRATION_READY：NO
PRODUCTION_BLOCKED：YES
PRODUCTION_AUTHORIZED：NO
```

## 7. 为什么不是 MIGRATION_READY

1. 23/25 主体关系未确认；
2. 25 付款缺失，330,478.70 不能认定为真实应付；
3. 期初未确认；
4. 无原始逐票核销；
5. 0 个业务凭证附件；
6. 会计制度/科目/税率/核定未确认；
7. 生产备份/恢复未演练；
8. Windows SID/ACL/符号链接未验证；
9. 生产迁移未授权。

## 8. 结论

```text
历史记录零静默丢失：PASS
目标血缘：PASS（直接+派生）
staging 彩排：PASS
真实进程终止：PASS
WAL 风险：已证实
生产准入：BLOCKED
```

R5 完成了所有可安全执行的技术彩排，但没有把技术通过冒充经营授权。  
正式迁移必须等待 `R5_USER_CONFIRMATION_REQUIRED.md` 的 A01–A03、B01–B04、C03–C07、D02 关闭，并另行授权。
