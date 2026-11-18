# V6.1 安全与权限独立审计

- 日期：2026-11-17（2026-11-18 权限验证补丁复核）
- 本轮执行：
  - 安全/路径/注入/隔离：**106 / 0 / 0 / 0**
  - 权限监听器隔离/自动二次验证：**1 / 0 / 0 / 0**（`SecuritySessionListenerTest`）
  - 数据集权限矩阵：**3 / 0 / 0 / 0**
  - 现代页面撤权：**1 / 0 / 0 / 0**（新增，发现并修复旧快照残留）
  - BSG 控制套件：`BSG_CONTROLS_VERIFIED`
  - G0V2-14 污点：`PASS`（40 sink / 21 flagged）
  - CVE 例外门禁：`PASS`
  - OSV：37 运行时依赖 0 已知漏洞
- 状态：权限/会话/数据隔离为当前范围内 PASS；R7-EXC-001 仍待审；G0-1 仍 BLOCKED。

## 1. 权限矩阵

| 场景 | 期望 | 结果 |
|---|---|---|
| 无登录会话读数据集 | 拒绝 | PASS（D49-01 修复：适配器会话绑定） |
| 会话过期/撤销 | 拒绝 | PASS（`FamilySecurityTest`、`PermissionMatrixAcceptanceTest`） |
| 无模块 BROWSE | 拒绝 | PASS |
| 无 COST | 成本/毛利拒绝 | PASS |
| 无 EXPORT | 导出拒绝 | PASS |
| 仓库不可见 | 行/汇总仅可见仓 | PASS |
| 聚合前过滤 | ABC 分母不含隐藏仓 | PASS |
| 跨成员/隐私账单 | 仅授权数据 | PASS（`FamilyFinanceAuthorizationTest`/`AuthorizedTxnFilterTest`） |
| 管理员二次验证 | 备份/恢复/凭据 | PASS（正式流程） |
| 撤权即时生效（数据集） | 清空旧行 + 拒绝 | PASS |
| 撤权即时生效（智能库存） | 清空旧快照/成本 | **V6.1 修复后 PASS** |

## 2. 注入与边界

| 检查 | 测试 | 结果 |
|---|---|---|
| SQL 注入/模糊输入 | `TxnRepositoryTest` 29、`ConsistencyFuzzTest` 2 | PASS |
| 参数绑定/无字符串拼接 SQL | BSG + R7 + G0V2-14 | PASS（R7 例外未启用） |
| 路径穿越 | `PathBoundarySecurityTest` 10 | PASS |
| 备份所有权/跨账本 | `RestoreOwnershipIsolationTest` 1 | PASS |
| CLI 隔离 | `BillingCliIsolationTest` 1 | PASS |
| 生产路径守卫 | `AppPathsProductionTest` 4 | PASS |
| 导出身份绑定 | `ExportActorBindingTest` 10 | PASS |
| 库存访问基础 | `InventoryAccessFoundationTest` 36 | PASS |
| 凭据字面量 | BSG 提交门禁（14 次提交 BSG_OK） | PASS |

## 3. V6.1 新发现与修复

**F-V61-01（P1，成本数据残留）**：智能库存页面打开并计算后，若运行期撤销 COST，
页面切换时不重新校验，旧成本/建议仍显示。

修复：
- `DecisionCenterPageController.onShow` 每次显示重新校验会话、INVENTORY BROWSE、COST、EXPORT；
- 权限变化/会话失效时调用 `DecisionCenterView.clearForPermissionChange`，清空快照与页签；
- 导出按钮随权限更新；
- 新增测试 `revokingCostClearsOpenDecisionCenterSnapshot`（5/0）。
- 同时将页面标题中的“隔离账套”改为正式产品措辞。
- **F-V61-05（P1，迟到计算结果）**：撤权时若后台计算仍在运行，完成回调可能回填旧快照；
  计算失败路径也可能保留旧成本。修复：`accessValid` 代际标志丢弃迟到结果；权限类计算失败
  清除快照/页签，普通失败才保留旧快照（并明确提示）。
- **F-V61-07（P1，权限保存体验/一致性）**：库存权限页登录超过 5 分钟后保存，Service 拒绝
  但页面没有 PIN 输入框；同时 `notifyPermissionsChanged` 任一监听器抛异常会把已成功的授权
  反向报成“保存失败”。修复：保存前 `needsRecentVerification` → 自动 `MemberLoginDialog.reverify`
  → `adoptReverified` → 再写 Service；监听器逐个隔离并记日志。
  测试：`SecuritySessionListenerTest` 1/0；正式全量 1350/0/0/23。

## 4. 例外与历史阻断

| 项目 | 状态 | 说明 |
|---|---|---|
| R7-EXC-001 | `PENDING_USER_DECISION` | 哈希绑定/补偿控制存在；未批准、未启用；门禁对 pending 默认拒绝 |
| G0-1/Mimosa | `BLOCKED` | 历史 `scanner_enobufs`；2026-11-18 深度扫描 `INCONCLUSIVE`（4 条既有 tools 静态 advisory、覆盖缺口），不等同 PASS |
| CVE 远程 CI | PARTIAL | 本地周任务 + OSV 手工扫描；无远程 CI 凭据 |
| 第二 Windows 用户 | BLOCKED | 用户明确不提供；未创建账户/未提权 |

## 5. 结论

- 当前授权范围内权限/会话/注入/路径安全测试通过；
- 新发现的成本残留已修复并验证；
- 不宣称项目整体安全、不宣称 R7 例外已批准、不把 G0-1 改为 PASS。
