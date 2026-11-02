# PHASE5 PHASE 4 COMPATIBILITY ACCEPTANCE

> 日期：2026-11-02（FINAL ACCEPTANCE CLOSURE V3.0）
> Phase 4 标签：`billing-phase4-final` → `488713a`
> 当前版本：Billing 2.1.0 / Schema V2
> 结论：**UI 创建的 Phase 4 数据兼容 PASS；Phase 4 `seed-demo` 原始演示库 PARTIAL（缺 resource_access）。**

## 1. 旧账本来源

- 从 `488713a` 的 `git archive` 构建 Phase 4 代码（`2.0.0-phase4-rc1`，Schema V2）；
- 在隔离目录运行 Phase 4 `BillingCli initdb` + `seed-demo`；
- 未读取、复制或修改正式 `data` / `dist` / 用户 AppData 账本。

Phase 4 生成基线：

| 项 | 值 |
| --- | ---: |
| SHA-256 | `800d0a78cd6fd19cf063b13606c8ae81320f3a45536dde7c2d960f47665ba063` |
| 账单 | 145（115 支出 / 12 收入 / 17 转账 / 1 作废） |
| 账户 | 4 |
| 分类 | 66 |
| 预算 | 4 |
| 固定账单 | 3 |
| 成员 | 3 |
| 隐私授权 | 0 |
| 账户余额 | 现金 635.00；工资卡 92,216.40；微信 25,068.50；支付宝 12,695.50 |

## 2. 原始 seed-demo 打开结果（PARTIAL）

2.1.0 直接打开原始 Phase 4 seed-demo 库：

- schema/完整性检查通过；
- **只显示默认「现金」账户 635.00**，另外 3 个账户不可见；
- 根因：Phase 4 `seed-demo` 用 `AccountService.create` 直接建账户/账单，未写 `resource_access`；数据库只有 1 条账户 access。
- 这是 **Phase 4 演示命令的访问元数据缺口**，不是 2.1.0 读取失败；但它会让使用过 seed-demo 的旧库在 2.1.0 中看不到历史账户/账单。

**原始 seed-demo 兼容：PARTIAL/风险项，不写成 PASS。**

## 3. UI-like 合成账本结果（PASS）

为验证 Phase 4 正常 UI/服务路径创建的账本，在隔离副本中补齐缺失的 `resource_access`（账户/账单/预算/固定账单，owner=默认家庭成员，visibility=FAMILY；账户 1 保留 PRIVATE）。这是测试夹具的访问元数据回填，不改金额、账单、分类、预算或固定账单。

2.1.0 打开结果：

| 项 | 升级前 | 2.1.0 打开/导出后 |
| --- | ---: | ---: |
| 账单 | 145 | 145 |
| 账户 | 4 | 4 |
| 分类 | 66 | 66 |
| 预算 | 4 | 4 |
| 固定账单 | 3 | 3 |
| 成员 | 3 | 3 |
| 隐私授权 | 0 | 0 |
| 工资卡余额 | 92,216.40 | 92,216.40 |
| 微信余额 | 25,068.50 | 25,068.50 |
| 支付宝余额 | 12,695.50 | 12,695.50 |
| 现金余额 | 635.00 | 635.00 |

截图：

- `v3-phase4-dashboard2.png`
- `v3-phase4-accounts2.png`（4 个账户、总资产 130,615.40）
- `v3-phase4-report2.png`（收入 18,500 / 支出 6,349.30 / 结余 12,150.70）

CSV/XLSX：

- `报表_20261102_143213.csv` 5,836 bytes
- `报表_20261102_143219.xlsx` 13,364 bytes，8 Sheet

## 4. 结论

- Phase 4 **正常 UI/服务创建的账本**：历史账单、账户余额、分类、预算、固定账单、报表、CSV/XLSX 均兼容，金额未变；
- Phase 4 **`seed-demo` 演示库**：原始库缺 `resource_access`，2.1.0 会隐藏 3 个账户及其历史，属于未关闭兼容风险；
- 未对正式用户数据执行任何迁移或修复。
