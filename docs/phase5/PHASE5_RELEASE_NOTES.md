# Billing 2.1.0 发行说明（最终候选）

> 状态：**最终候选（B 级），未正式发布**。
> 正式 dist 未替换；正式 Git tag 未创建；未 push。
> 版本：2.1.0；Schema V2（20 表 / 34 索引 / 8 触发器 / 2 视图）。

## 新增

- 专业报表工作台：本月/上月/本季/上季/本年/上年/自定义，比较期，TOP N，异步/取消，页签按需加载。
- 收支汇总、储蓄率、分类、收入、成员、成员×分类、固定/弹性支出、消费时间分布、账户可见资金流、预算偏差/超支构成、年度报告。
- 账户 `periodComplete` 由授权可见计数判断，不再恒为 false。
- 报表级 CSV/XLSX 导出（多 Sheet、金额数字格式、BOM、公式注入防护、不覆盖、授权明细 Sheet）。
- 真实 A4 多页打印：页眉/页脚/页码/总页数、跨页表格重复表头、续页标记、打印预览；PDF 由 Windows Print to PDF 生成。
- 历史导入授权诊断/修复：只读诊断、dry-run、证据确定性规则、备份、事务、审计、幂等。
- P5-0 导入安全修复：按 actor 可见账户解析、写入复核、导入交易资源归属。
- 授权筛选单值缺陷修复；报表缓存键包含 actor/role/session/分析版本。

## 验证

- 最终代码 HEAD：`19a023ab9c8787c0048eb61a98c607c0e442e7ee`。
- `mvn -B clean verify`：**957 / 0 / 0 / 2**，BUILD SUCCESS（105 个 Surefire XML）。
- 独立克隆（`19a023a`）：957 / 0 / 0 / 2，BUILD SUCCESS。
- 100,000 笔隔离数据：冷启动 summary 148ms；summary 中位数 152ms；category 164ms；member 180ms；structural 895ms；accounts 822ms；annual 1,443ms；峰值堆 563MB；GC 21 次/278ms。
- 安全包 109 用例通过。
- H6 候选 JAR 33/33 业务链通过；真实窗口登录页启动/关闭、error.log 0。
- 89 张真实 Stage 视觉截图 + 本轮 F1/F3/F6 真实窗口截图。

## 本轮最终质量修复

- 编辑账单在二次验证过期时先弹 PIN，不再保存后才报错。
- 切换收入/支出后快捷分类立即刷新，不再保留另一类型的快捷项。
- 新增账户提供「家庭可见 / 仅自己可见」选择，默认 PRIVATE；创建前预检二次验证。
- 账单列表「作废/撤销作废」按钮改为监听 `selectedItemProperty`，选中正常账单后可用。
- 关键词搜索不再把 `remark IS NULL` 的账单错误纳入结果（两处授权/非授权 SQL）。

以上均有新增回归测试，测试数 952 → 957。

## 已知限制

- 多页 PDF 已用 Microsoft Print to PDF 生成 6 页 A4 并验证页眉/页脚/续页表头；**单页 PDF 被产品能力阻断**：空账本仍 5 页，报表没有单页入口；只打印第 1 个节点的页脚是 `1/6`，不作为单页证据。
- F1 完整 33 步 GUI 点击流仍为 PARTIAL；成员/账户创建、成员切换、手动备份/恢复、转账未全部点击。
- F3 多数故障/无权限视觉态未注入；访客数据安全页已真实截图。
- T12-A/T12-B NOT TESTED（Windows 符号链接权限）。
- Mimosa 最终 diff 深度扫描 0 findings；扫描运行时仍 inconclusive/partial，未声明安全认证通过。
- SQL 执行计数、FX 帧时间未测；100K 峰值堆 563MB。
- 未签名、无安装器/自动更新。

## 最终候选包

- 位置：`%TEMP%\Billing-2.1.0-Final-Quality-Candidate-19a023a\Billing`
- 构建 HEAD：`19a023ab9c8787c0048eb61a98c607c0e442e7ee`
- 文件：187（186 项 SHA256SUMS，不含自身）；94 MB；31 个 app JAR；无测试依赖。
- `Billing.exe` SHA-256：`0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91`
- `app/billing.jar` SHA-256：`4b23cf5496bdfb11e85b0f39aee2f71d16cc24a6daa0091465a6c07366e7322a`
- `app/Billing.cfg` SHA-256：`b8e92744866521f27801db0c50d1c657c672b9f422bfa94cfb34b12cac973c36`
- `Billing.exe` 未签名（Status=NotSigned）；便携包启动、schema v2 体检、自动备份、正常关闭通过。
- 最终候选副本 CLI `check --full`：20/34/8/2、结构指纹一致、数据体检通过、EXIT 0。

## 数据安全

- 未修改真实账本/备份；候选与 H6 验收使用隔离临时数据。
- 正式替换 dist、创建 tag、push 仍需用户明确授权。

## 结论

**B。** 可作为 2.1.0 最终候选包评审；不能写成“Phase 5 全部完成/正式发布”。
