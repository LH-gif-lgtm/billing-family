# V4.8 会话与权限矩阵（统一身份 / 会话 / 授权）

- 日期：2026-11-17；结论：**身份、会话、模块/操作、库存动作/仓库、COST、EXPORT 全部由正式服务执行；
  UI 只呈现结果；运行期撤权即时生效（不显示旧数字）**
- 边界：隔离 SQLite 测试身份；不接触真实用户记录；不改变正式载荷

## 1. 权限模型（复用正式实现，无第二套）

| 层 | 实现 | 语义 |
|---|---|---|
| 家庭身份 | `AppServices.authenticationService()` + `FamilySecurityRepository` | 登录/锁定/二次验证/会话；`AccessContext{identityId, memberId, role, sessionId}` |
| 家庭角色 | `FamilyRole`（ADMIN/MEMBER/GUEST 等）+ 隐私授权（家庭/个人公开/隐私） | 管理员不默认读取他人私密数据（沿用既有策略） |
| 商贸模块×操作 | `TradeOperatorRepository.grant(operatorId, module, operation, allowed)` + `TradeAuthorizationService.require` | BROWSE/EXECUTE/APPROVE/EXPORT/VOID 等；服务边界强制 |
| 库存动作×仓库 | `TradeInventoryPermissionRepository.setAction/setWarehouse` + `TradeInventoryAccessService` | OVERVIEW/DETAIL/LEDGER/COST/TRANSFER_CREATE/… 按仓库 |
| COST 遮蔽 | overview 成本字段 + 适配器/决策中心 null 化 | 无 COST：金额为 "—"/null，不显示旧数字 |
| EXPORT | 模块 EXPORT + 适配器 requireExport + 决策中心导出禁用 | 撤权后导出拒绝 |

## 2. 矩阵（本轮实际执行/复核）

| 场景 | 预期 | 实测证据 |
|---|---|---|
| 有效用户（隔离身份） | 可读授权模块 | UnifiedProductShellStageTest：用户/角色渲染、商贸/报表/数据集可导航 |
| 无会话 | 拒绝 | `securitySession().requireCurrent()` 抛错路径（正式服务既有测试）；壳回退"未识别" |
| 过期会话 | 拒绝 | 正式会话层（既有 1297 项回归覆盖） |
| 伪造身份 | 拒绝 | 正式服务不接受 UI 传入 operatorId（适配器从上下文取 operator；见 V4.0 审计） |
| 运行中撤 COST | 金额立即隐藏 | 场景 H（服务级：capital null）+ 壳测试（首页金额 "—"、COST 徽标 "—"） |
| 运行中撤 EXPORT | 导出拒绝 | 场景 H：`adapter.export("inventory-balance")` AccessDenied；壳导出按钮构造时按权限禁用 |
| 跨成员 | 隔离 | 正式隐私/授权层（既有测试）；隔离夹具使用独立身份 |
| 跨仓库 | 仓库动作拒绝 | 适配器 OVERVIEW/DETAIL 仓库范围（既有测试，V3/V4.1） |
| 访客只读 | 写操作禁用 | 正式 `readOnly` 语义（合成壳演示 + 正式服务拒绝） |
| 特权操作（审核/反冲） | 需对应操作权限 | 正式服务 require(APPROVE/VOID)；V4.2/V4.4 测试沿用 |
| 恢复后授权状态 | 重新验证 | 正式会话在恢复后重新校验（V3 备份恢复测试沿用；候选重开账本重新认证） |

## 3. 撤权即时生效的关键实现点

1. 适配器与决策中心每次读取都以 `operatorId` 现场调用 `authorization.require/access.can`（无缓存授权快照）；
2. 决策中心重算后 `unitCost=null` → `capital=null`（不显示旧金额）；
3. 壳首页每次进入都重建 `HomeSummary`（无权限即 "—"）；
4. EXPORT 按钮在壳构造时按权限置灰；服务边界二次拒绝（不依赖按钮状态）。

## 4. 未验证/残余

- 真实多成员并发撤权压测：PARTIAL（单进程顺序撤权已验；并发会话撤销属 V4.9）。
- 正式载荷内的权限矩阵沿用历史 1297 项回归（本轮未重复全量，主源码零变更）。
