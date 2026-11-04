# LEGACY ASSET REGISTER — 逐项登记说明

- 日期：2026-11-04
- 明细文件：`LEGACY_ASSET_REGISTER.csv`（UTF-8 BOM，473 条数据行）
- 生成器：`tools/generate_legacy_register.py`（只读 `legacy-re` 证据，可重跑）
- 结论：**旧功能目录已逐项登记；业务实现尚未开始**

## 1. 数量核对

| 类别 | 登记数 | 说明 |
| --- | ---: | --- |
| `DOC_TYPE` | 17 | 含 1 个“期初余额”伪类型；16 个真实业务类型 |
| `DOC_SUBTYPE` | 32 | 含 1 个“期初余额”伪子类；**31 个真实业务子类** |
| `PERMISSION` | 148 | 旧 `o_PrivilType` 全量 |
| `REPORT` | 114 | 旧 `Report` 表的 114 个报表样式 |
| `APT_TEMPLATE` | 14 | 去重后的逻辑模板；原目录存在 2 份物理副本 |
| `LAYOUT_FILE` | 20 | 16 个 `Find_Rec_*` + 4 个报表 grid 布局 |
| `EXCEL_TEMPLATE` | 34 | 34 个 `.xls` 导入模板（含简单/示例/全字段） |
| `FORM` | 94 | 旧 `Form_Height_Width` 窗体尺寸记录 |
| **合计** | **473** | 每项有稳定 `asset_id` |

> 任务书口径“17 类 / 31 子类”是**业务口径**：17 个参考类型中包含“期初余额”，32 条参考子类中包含
> “期初余额”。登记表保留伪类型以保证迁移可追溯，但业务实现按 16 类 + 31 子类推进。

## 2. 字段口径

| 字段 | 含义 |
| --- | --- |
| `asset_id` | 稳定登记 ID，如 `REPORT-087` |
| `category` | 上述 8 类 |
| `legacy_id` | 旧库主键/编号；报表为 `ReID`，权限为 `doid`，模板为文件名 |
| `parent_id` | 旧父级（子类为 `billtype`，权限为 `privilid`） |
| `name` | 旧名称（未翻译、未美化） |
| `evidence_source` | 证据文件相对路径 |
| `evidence_level` | `E0`–`E3`，见下表 |
| `verification_status` | `OBSERVED_*` / `NAME_ONLY` / `NOT_AVAILABLE` |
| `implementation_status` | 467 条 `NOT_STARTED`；6 条采购/销售收货退货 `IN_PROGRESS`；0 条 `ACCEPTED` |
| `target_module` | 新系统目标模块 |
| `notes` | 旧表名、编号规则、MD5、限制等 |

## 3. 证据等级

| 等级 | 定义 | 当前适用 |
| --- | --- | --- |
| `E0` | 只有目录/文件名，无结构或数据 | 未使用 |
| `E1` | 有参考数据、表结构、表头或名称目录 | 本表全部 473 项 |
| `E2` | 有数据聚合/恒等式/对账基线 | 部分业务域有，但未逐项绑定到本表 |
| `E3` | 有旧程序真实操作前后验证或黄金样本 | **0 项**；旧 UI 已放弃，报表/成本等仍 BLOCKED |

## 4. 重要限制

1. 114 个报表只有名称和样式，**公式/列/打印布局 NOT_AVAILABLE**。
2. 14 个 `.apt` 只有文件名，内容不可解；不得声称已提取公式。
3. 20 个 `.mjp` 布局为 LONGBINARY，未解码；不得复用旧二进制。
4. 148 个权限只有“模块 × 操作”目录，角色矩阵为空，**授权关系未还原**。
5. 34 个 Excel 模板只有表头和尺寸，必填/唯一/错误处理未验证。
6. 94 个窗体只有内部名/尺寸，中文标题、字段、按钮 NOT_AVAILABLE。
7. 当前 467 条 `NOT_STARTED`、6 条 `IN_PROGRESS`（采购/销售收货退货），没有 `ACCEPTED`；不得把 P2 核心切片写成旧功能全部复刻。

## 5. 更新规则

- 实现某条目时，只改该行的 `implementation_status`，并在提交/测试中引用 `asset_id`；
- 不允许批量把整类改成 `TESTED` 而没有逐项测试证据；
- 新增旧功能证据时，先补 CSV 再改代码；
- 若发现旧条目名称/ID 有误，保留原行并新增修正行，不删除历史。
