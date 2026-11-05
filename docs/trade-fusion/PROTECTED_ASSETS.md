# PROTECTED ASSETS — 融合工程受保护资产

- 日期：2026-11-04
- 审计方式：只读枚举 + SHA-256；不启动 GUI，不打开真实账本连接，不写发行目录
- 结论：**账本/发行/旧原件未变；根 `logs/` 有已记录的测试写入变化（第 5 节）**

## 1. 产品内受保护资产

| 资产 | 路径 | 当前文件数 | 关键 SHA-256 | 处理规则 |
| --- | --- | --- | --- | --- |
| 个人发行版 | `release-personal/Billing/` | 188 | `Billing.exe` `0bb30c47…efeaf91`；`app/billing.jar` `124fb674…2cb8c` | 只读；不得被新构建覆盖 |
| 正式旧发行版 | `dist/Billing/` | 213 | `Billing.exe` `91278cf4…7c053`；`app/billing.jar` `a10e6148…edc8f3b` | 只读；含真实家庭账本 |
| 旧发行前保留版 | `dist/Billing.pre-final-20261101/` | 214 | 见 `docs/project-cleanup/evidence/dist-pre-final-*.sha256` | 只读 |
| 根开发账本 | `data/` | 4 | `billing.db` `c00d9065…a9d5ae`；WAL 空；SHM `fd4c9fda…389eb` | 不打开写连接；测试必须用临时库 |
| 根备份 | `backup/` | 6 | 6 个 `*.db`；清单 `docs/project-cleanup/evidence/root-backup-*.sha256` | 只读；不删除/不覆盖 |
| 根日志 | `logs/` | 31（P0 29 + P1-V3 测试新增 2） | 清单 `docs/project-cleanup/evidence/root-logs-*.sha256`；P1-V3 变化见第 5 节 | 不再写新日志；测试日志已改 `target/test-logs` |
| 根配置 | `config/` | 1 | `app.properties` `1d5c95b9…b81f06` | 不修改 |
| 验收环境 | `billing-acceptance/` | 238 | 未纳入 Git；见目录内证据 | 只读；不是正式发行目录，但不得覆盖 |

### 1.1 当前复核值

```text
release-personal/Billing/Billing.exe      0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91
release-personal/Billing/app/billing.jar  124fb674a050c69525355017e42b51820b33f164a7af784eb7d4b7527ee2cb8c
dist/Billing/Billing.exe                  91278cf485faa282b419a3a6664b1fd1a237b4578129c6870ec88ea6ae27c053
dist/Billing/app/billing.jar              a10e614836ff4271b35b1d8e220648135338aec61e7fd7024330bdc51edc8f3b
dist/Billing/data/billing.db              dffde84c9e756813eefaee1e156354e813ce77c9c32655db247363e97bf54be3
data/billing.db                           c00d90654b99fe554d7622395f654b1ba0b983fbe5c076a0478e7bf63ea9d5ae
```

这些值与 `docs/project-cleanup/CLEANUP_PROTECTED_ASSETS.md` 的清理前后基线一致。
根账本 `billing.db` 与清理前 `root-data-before.sha256` 一致。

## 2. 旧系统原始资产

| 项 | 值 |
| --- | --- |
| 原始目录 | `C:\Users\L.L\Desktop\小管家商贸通` |
| 受保护文件 | **112 个**（不含 `legacy-re/` 工作区与工具状态） |
| 清单 | `legacy-re/evidence/asset-inventory.csv`（112 行） |
| 本轮复核 | **112/112 SHA-256 一致；0 bad；0 missing** |
| 属性 | 原始文件只读；未运行旧程序；未写入 |
| 旧工作副本 | `legacy-re/working-copies/app/`，与原始分离；允许旧程序写工作副本 |
| clean 分析副本 | `legacy-re/database-analysis/clean-copies/`，从原始只读复制 |

关键旧库哈希（原始）：

```text
DATA\25\25.mdb  8f13110d…a0a8a4   （完整值见 asset-inventory.csv）
```

## 3. 禁止事项

1. 不修改、删除、移动、重命名任何上表资产。
2. 不将测试数据库、演示数据、构建产物写入 `data/`、`backup/`、`logs/`、`config/`。
3. 不以新构建覆盖 `dist/` 或 `release-personal/`；新发行必须使用新目录并单独验收。
4. 不把 Access 凭据、PIN、加密密钥、真实个人数据写入日志/报告/提交。
5. 不修改旧系统原始目录；旧程序只能在独立工作副本上运行。
6. 不修改远程仓库；本轮只允许本地分支提交。

## 4. 审计命令（可复现）

```bash
# 产品内关键哈希
sha256sum release-personal/Billing/Billing.exe release-personal/Billing/app/billing.jar \
          dist/Billing/Billing.exe dist/Billing/app/billing.jar \
          dist/Billing/data/billing.db data/billing.db

# 旧原始资产：按清单逐项校验
python -I - <<'PY'
import csv, hashlib, pathlib
root = pathlib.Path(r"C:\Users\L.L\Desktop\小管家商贸通")
rows = list(csv.DictReader((root / "legacy-re/evidence/asset-inventory.csv").open(encoding="utf-8-sig")))
ok = bad = miss = 0
for r in rows:
    p = root / r["path"]
    if not p.is_file():
        miss += 1
    elif hashlib.sha256(p.read_bytes()).hexdigest().lower() == r["sha256"].lower():
        ok += 1
    else:
        bad += 1
print(f"manifest={len(rows)} ok={ok} bad={bad} miss={miss}")
PY
```

本轮结果：`manifest=112 ok=112 bad=0 miss=0`。

## 5. P1-V3 日志目录事件（必须记录）

P0 基线时根 `logs/` 为 29 文件；P1-V3 早期全量测试后为 31 文件。变化：

| 文件 | P0 哈希 | P1-V3 当前哈希 | 说明 |
| --- | --- | --- | --- |
| `logs/application.log` | `578b3947…` | `e54593d86163caa98e53b75b57a97a48ab03311f8d067810718ea2183fe2258e` | 测试 JVM + 崩溃子进程日志写入 |
| `logs/error.log` | `42d4835e…` | `c874ce05b242b4f3cd51c011cba7529a4bdca85d9cd3c151891aa5a6b15c8a66` | 测试错误日志写入 |
| `logs/application.2026-11-04.0.log.gz` | — | 新增 | 测试运行滚动产生 |
| `logs/application.2026-11-04.1.log.gz` | — | 新增 | 测试运行滚动产生 |

- 原因：测试 JVM 与 `CrashHarness` 子进程未设置 `billing.logs.dir`，Logback 默认使用项目根 `logs/`；
- 已修复：
  1. Surefire 设置 `-Dbilling.logs.dir=${project.build.directory}/test-logs`；
  2. `ProcessLauncher` 给崩溃子进程传临时日志目录；
  3. 定向 `CrashTest` 前后根 `logs/application.log` 哈希保持不变；
- **未对旧日志做恢复/覆盖**；旧内容无法证明未变，不能宣称根日志完全未动；
- P2 全量（1057 项）前后根 `logs/application.log`/`error.log` 哈希未再变化；
- P2-R 全量（1062 项）前后根日志哈希同样未再变化；
- P2-R3/R4 全量（1066 项）前后根日志哈希同样未再变化；
- 其他受保护资产（`data/`、`dist/`、`release-personal/`、旧原件）关键哈希未变。
- 该事件不影响业务账本数据，但属于受保护资产范围，后续验收必须按“已发生变更”处理。

## 5.1 F2 门禁复核（2026-11-05）

- `data/billing.db`、`dist/Billing/data/billing.db`、`dist/Billing/app/billing.jar`、
  `release-personal/Billing/app/billing.jar`、两个 `Billing.exe` 哈希与第 1.1 节完全一致；
- 旧系统原始资产按 `asset-inventory.csv` 逐项校验：`manifest=112 ok=112 bad=0 miss=0`；
- 根 `logs/` 仍为 31 文件；`application.log` 与 `error.log` 哈希仍为
  `e54593d86163caa98e53b75b57a97a48ab03311f8d067810718ea2183fe2258e` 与
  `c874ce05b242b4f3cd51c011cba7529a4bdca85d9cd3c151891aa5a6b15c8a66`，本轮未再写入；
- 未修改 `dist/`、`dist/Billing.pre-final-20261101/`、`release-personal/`、真实用户根、
  旧原件与远程仓库；
- F2 全量 1089 项测试、Mimosa 深度扫描 0 findings（凭据见
  `P2_R_FINAL_F2_SECURITY_REVIEW.md`）。
- F3 全量 1096 项测试后再次复核：上述关键哈希、旧原件 112/112、根 31 个日志均未变化；
  F3 只新增 `TradeAccountingEventRepository/Service/Test` 与文档，未触碰受保护目录。
- P3-A 全量 1100 项测试后复核：schema v8 / 67 表；上述关键哈希、旧原件 112/112、
  根 31 个日志仍一致；未修改受保护目录或远程仓库。
- P3-B 全量 1110 项测试后复核：schema v9 / 73 表；成本引擎只写临时测试库；上述关键哈希、
  旧原件 112/112、根 31 个日志仍一致。
- P3-C/D/E 全量 1117 项测试后复核：schema v10 / 79 表；凭证/总账/关账/报表只读已过账凭证，
  测试只写临时库；上述关键哈希、旧原件 112/112、根 31 个日志仍一致。
- P3-FINAL F1-F4 全量 1125 项测试后复核：schema v12 / 82 表；仅临时测试库写入；
  上述关键哈希、旧原件 112/112、根 31 个日志仍一致；旧原件未写、未合并账套。

## 6. 后续门禁

- 每次构建/迁移/验收前后，必须复核第 1 节关键哈希；
- 任何受保护资产变化，先停止、记录、定位，不得用“重新生成”掩盖；
- 新版本只能写入新的候选目录，验收通过后才由用户决定是否替换正式目录。
