# R12-06f 真实 Jet MDB 只读读取器报告

日期：2026-11-13
实现：`p5-modern/billing-integration/.../migration/mdb/JackcessMdbReader.java`
依赖评审：`R12_MDB_DEPENDENCY_REVIEW.md`

## 已证明

使用 Jackcess 生成合法 Jet 4（V2000）测试库（**合成内容，非真实小管家库**），写入
商品资料/往来单位/库存余额/应收应付/记账凭证五张表，然后：

```text
probe：JET4，syntheticFixture=false
describe：列出五张表及列
read：五张表全部行；日期转为 ISO 日期；金额为文本
LegacyMdbMapper + LegacyMigration.plan：结构完整、业务校验通过
源文件 SHA-256 前后一致（只读）
默认 UnavailableMdbReader：仍抛 REAL_MDB_DECODER_UNAVAILABLE（失败关闭）
```

测试：`LegacyMdbReaderTest` 10 项、`MigrationPreviewTest` 3 项；全集成 100/0/0/0。

预演 GUI 文件选择现在支持：

- 合成夹具：进入预演，产生 8 类隔离。
- 真实 Jet MDB：只读读取五张候选映射表；缺失表/列进入隔离清单；界面明确显示
  “真实 MDB 只读 · 字段兼容未验证”。
- ACCDB/未知格式/符号链接：拒绝并显示原因。

## 未证明

- **真实小管家库兼容性**：没有获准隔离副本，字段名、编码、精度、日期语义、主外键关系
  均未用真实库验证；当前映射档 `XGJ_V1` 只是候选。
- ACCDB（ACE）未支持；Jet 3 未单独用样本验证（代码识别但未生成测试）。
- 复杂列/二进制列会拒绝整表读取，尚未实现针对性提取。
- 真实库若包含链接表、查询或损坏页，行为未验证。
- 依赖 CVE 扫描未执行（见依赖评审）。

## 状态

`REAL_JET_FORMAT_DECODE_TESTED`；`REAL_XGJ_MDB_COMPATIBILITY = NOT_VERIFIED`。
不得据此宣称历史迁移验收通过，也不得对真实库执行提交/写操作。
