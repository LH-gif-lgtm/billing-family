# Billing 2.1.0 发行说明（候选）

> 状态：**Release Candidate，未正式发布**。
> 正式 dist 未替换；正式 Git tag 未创建；未 push。
> 版本：2.1.0；Schema V2（20 表 / 34 索引 / 8 触发器 / 2 视图）。

## 新增

- 专业报表工作台：本月/上月/本季/上季/本年/上年/自定义，比较期，TOP N，异步/取消。
- 收支汇总、分类、收入、成员、成员×分类、账户可见资金流、预算偏差、年度报告。
- 报表级 CSV/XLSX 导出（多 Sheet、金额数字格式、BOM、公式注入防护、不覆盖）。
- JavaFX 一页式正式摘要打印；PDF 通过 Windows Print to PDF。
- P5-0 导入安全修复：按 actor 可见账户解析、写入复核、导入交易资源归属。
- 授权筛选单值缺陷修复：单类型/单状态不再因 NULL 补槽而失效。

## 验证

- `mvn -B clean verify`：937 / 0 failures / 0 errors / 2 skipped。
- 100,000 笔隔离数据：summary 592ms、category 583ms、member 583ms、memberCategories 1,199ms、
  accounts 1,012ms、annual 3,327ms、XLSX 547ms；六报表串行约 7.2s。
- 新增导入安全、报表权限、筛选、导出测试。

## 已知限制

- 固定/弹性支出、储蓄率、消费时间分布、预算超支归因未完成。
- 账户流仅可见交易，`periodComplete=false`；不提供完整期初/期末对账。
- 打印为单页摘要；多页分页/页码/页眉页脚/完整表格未完成；无 PDF 库/图片导出。
- 报表导出无明细 Sheet。
- 10 万笔性能未达 500ms 首屏目标（summary 592ms），完整六报表约 7.2s。
- 历史孤立导入记录未自动回填；T12-A/T12-B NOT TESTED；Mimosa partial/inconclusive。
- 未做第五阶段视觉基线截图与完整人工桌面验收。

## 候选包

- 位置：`%TEMP%\Billing-2.1.0-Release-Candidate-20261101\dist\Billing`
- `Billing.exe` SHA-256：`0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91`
- `app/billing.jar` SHA-256：`d7be8a8cd28161a5ff5bf4282429b5b6c38efbf49f5a2fa89b086e810f36f551`
- `app/Billing.cfg` SHA-256：`b8e92744866521f27801db0c50d1c657c672b9f422bfa94cfb34b12cac973c36`
- 190 文件（189 项 SHA256SUMS），约 94 MB；31 个运行 JAR，无测试依赖。
- `Billing.exe` 未签名（Status=NotSigned）；便携包启动、建库、schema v2 体检、自动备份通过。

## 数据安全

- 不修改真实账本/备份；候选包使用隔离数据验证。
- 正式替换 dist、创建 tag、push 仍需用户明确授权。
