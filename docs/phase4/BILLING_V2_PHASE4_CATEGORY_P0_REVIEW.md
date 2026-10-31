# Billing V2.0 分类 P0 修复独立审查记录

> 本文为补充授权前的历史审查。之后用户已决定 V2 只有家庭身份模式，并授权修复本文发现的两项阻断；当前实现及验证状态见 [分类 P0 验收记录](BILLING_V2_PHASE4_CATEGORY_P0_ACCEPTANCE.md)。历史发现与原始证据仍保留，不因修复删除。

日期：2026-10-30。状态：**审查未通过；触发任务书的新 P0/P1 停止条件，尚未完成最终验收。**

本记录不是完整回归或人工验收通过证明。原有未提交修复全部保留，本轮没有修改产品代码、测试、数据库或正式发行包，也未创建 Git 提交。

## 1. 已核实现场

- 分支：`phase4-local-intelligence`。
- HEAD：`acc65e324fd3ff4cd3c91dcdae8b89c5f27ac064`。
- `billing-phase4-complete` 目标：`92f4f0de654216a1c243fbe4d3ca963086002985`，未移动。
- 开工工作区：3 个已跟踪文件修改、4 个未跟踪文件，与交接列表一致。
- 已修改产品文件：`AppServices.java`、`CategoryService.java`、`CategoriesController.java`。
- 已新增但未提交：两个分类测试、写权限审计报告、交接文档。
- 正式 JAR 只做只读哈希核对，SHA-256：`2045DF44A0B842F43CE512061E0133A94F306A7488A69B0BF8CB2688A6B6CFB5`。未启动、未替换。
- 没有打开真实账本，也没有打开或修改 `Desktop/billing-acceptance` 的原始 P0 数据库。

## 2. 已知无会话放行问题：仍未修好

代码证据：

- `src/main/java/com/billing/service/CategoryService.java:65`：`requireCategoryWriter()` 取得 `currentOrNull()` 后，在 `current == null` 时直接返回。
- `src/main/java/com/billing/security/SecuritySession.java`：`logout()` 会把 `current` 清空；身份切换的清理阶段同样会清空。
- `src/main/java/com/billing/app/AppServices.java:209-230`：统一装配家庭身份、认证及 SecuritySession，没有通过明确运行模式将分类服务区分为非家庭版。
- `src/main/java/com/billing/BillingApplication.java:71-78`：正常启动要求成员登录。SmokeMode 跳过登录属于测试路径，不是合法非家庭模式的授权证据。

**结论：无当前会话不等于非家庭模式。现有守卫让家庭应用首次未登录、退出后等状态绕过分类写检查，不能按交接文档 §4.4 保留这一行为。**

这是静态调用链结论，本轮未通过运行应用或改写账本复现，不能描述为新增桌面复现证据。

现有 `nonFamilyModeStillWorks` 测试只是对相同 AppServices 不登录，并没有建立明确的非家庭运行模式。该用例不能作为无会话放行的设计依据。修复时应改正夹具授权前提，保留业务断言，不能用兼容测试作为生产绕过理由。

## 3. 新发现：第五个分类写入口未受保护

临时编号：`PERM-P0-CATEGORY-SORT-02`。分类服务未授权写入缺口，属于原 P0 修复遗漏。

调用链：

1. `src/main/java/com/billing/ui/viewmodel/CategoryViewModel.java:155-157`：公开方法 `moveTo(id, sortOrder)` 调用服务排序方法。
2. `src/main/java/com/billing/service/CategoryService.java:233-239`：公开方法 `updateSortOrder()` 仅确认分类存在，然后执行事务；**没有调用分类写权限守卫，也没有其他身份检查**。
3. `src/main/java/com/billing/repository/CategoryRepository.java:74-83`：执行参数化 SQL，实际修改 `category.sort_order` 与 `updated_at`。

当前补丁只守卫 create/update/deactivate/activate 四个方法，未覆盖第五个方法。服务直调仍有未授权业务写入路径，UI 禁用五个按钮不能关闭它。

边界说明：目前检索到 ViewModel 的调用入口，未找到现有 Controller 调用 `moveTo()` 的入口，**不声称已在真实界面通过拖拽复现**。本结论针对任务书明确要求的“绕过 UI 直接调用服务也必须拒绝”。未运行攻击性验证，没有改动原始 P0 现场。

按任务书 §9，发现新的 P0/P1 后停止后续测试，只保存证据并报告；因此本轮未继续代码修复、专项测试、全量构建或桌面验收。

## 4. 测试证据与缺口

只读核对现有 Surefire XML：

| 报告 | 文件时间（本机显示） | Tests | Failures | Errors | Skipped |
|---|---|---:|---:|---:|---:|
| `target/surefire-reports/TEST-com.billing.security.CategoryAuthorizationTest.xml` | 2026-10-30 14:42:58 | 12 | 0 | 0 | 0 |
| `target/surefire-reports/TEST-com.billing.ui.CategoryPageRoleGatingTest.xml` | 2026-10-30 14:43:00 | 3 | 0 | 0 | 0 |

这只是核实之前的 15 项专项报告存在且结果为绿，不是本轮重新运行，也不是完整回归。报告未自带源码树指纹，不能独立证明它们对应所有当前未提交内容。

793 是任务书提供的旧全量基线，本轮未重跑或重新完成其提交对应关系核验；808 只是原始新增用例数的算术预估，禁止写成实测结果。

当前没有新的真实 JavaFX 截图、分类数据库差异、无会话/排序拒绝证据；原 P0 不可关闭。

## 5. 建议的下一步最小修复范围（待确认）

1. 将遗漏的 `updateSortOrder()` 纳入同一分类写权限边界，不扩展为权限框架重构。
2. 正常 AppServices 装配的分类写方法必须取得有效会话；缺失、撤销、过期和停用身份拒绝。不得把 null 当成独立运行模式。
3. 先核实是否真的存在受支持的非家庭产品入口。当前证据不支持该假设；若不存在，不为旧测试新造生产绕过开关。业务测试夹具应正常建立合成写者会话。
4. 检查事务等待期间的身份变化及旧服务引用；补充受控同步测试，不靠随机 sleep。若必须调整全局权限框架才能解决，应另行报告影响范围。
5. UI 权限刷新应先清除旧可写状态，再校验当前有效身份；补无会话、失效及身份切换状态测试。
6. 对全部五个写入口覆盖管理员/成员合法操作、访客拒绝、缺失会话、退出、撤销、受控时钟过期、停用、身份切换；比较完整分类字段及成功审计记录，不能只比较名称和状态（排序也是业务变更）。
7. 最终代码运行 `mvn -B clean verify`，只汇总本次 Surefire/Failsafe XML，记录实际结果。
8. 全新隔离账本真实桌面验证 A/B/D，归档截图及数据差异；服务直调与自动化证据单独记录，不冒充人工操作。
9. 更新权限附录、最终验收报告与交接状态；先展示结果，等待用户批准后才提交。

## 6. 其余独立事项

以下是任务书与交接报告列出的待办，本轮未展开验证或修复：审计 operator 固定 local、旧 MemberViewModel 写路径、SettingService 角色范围、PrivilegedOperationsService 逐方法审计、多角色剩余人工操作、自然会话过期、后台授权撤销、备份恢复、Mimosa 覆盖不足。

不能将项目描述为“只差分类一个问题”或“依赖安全全部清零”：扫描未命中公告不代表完整安全认证，人工验收及其他已登记风险仍需独立收口。

## 7. 交付结论

**不建议批准当前分类修复提交或宣布 P0 关闭。** 原有改动完整保留；本轮仅新增本审查记录，并在未提交交接文档顶部添加复核提示。等待用户确认将第五个分类写入口纳入修复后继续。不得移动标签、修改 dist、真实账本、历史迁移或进入第五阶段。
