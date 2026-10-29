# Billing V2.0 项目上下文恢复报告

> 生成：2026-10-29。接管方式：只读核查（本报告生成过程**未修改任何业务代码、测试、Schema 或账本**）。
> 标注约定：〔源码/Git 已验证〕〔文档已验证〕〔交接背景，仍需核实〕〔未找到证据〕。

---

## 1. 当前仓库真实状态〔源码/Git 已验证〕

- 分支：`phase4-local-intelligence`；HEAD = `ca8153b`（工作区干净，0 项未提交）。
- HEAD 比交接描述的 `324b774` 前进 2 个**纯文档**提交：`b10eb1e`（归档权限人工验收的桌面证据与回归记录，24 文件）、`ca8153b`（多角色权限走查记录 + 访客刷新缺陷登记，70 文件，含 67 张验收截图中的增量）——**无产品代码变更**。
- 标签：`billing-pre-v2-upgrade` / `billing-phase2-complete`(`58578cd`) / `billing-phase3-complete`(`f1e7703`) / `billing-phase3-dashboard-v1` / `billing-phase4c-stability-checkpoint` / **`billing-phase4-complete`(`92f4f0d`，annotated)**——全部在位，未被移动。
- 工具链：Java 21.0.11、Maven 3.9.9。

## 2. 功能模块与技术架构〔源码/Git 已验证——本会话为第四阶段全程开发与验收方〕

- **基础账本**：`service/TransactionService`（支出/收入/转账、作废、批量、幂等 submit_token）、`repository/` 层 SQL（参数绑定）、`domain/` 值对象（Money 整数分）。
- **家庭与权限**：`security/`（AuthenticationService PBKDF2 PIN、SecuritySession、12h 会话 / 5min 最近验证）、`FamilyFinanceService` 授权门面（requireWriter / authorize）、`resource_access` 显式授权与撤销。
- **数据安全**：`BackupService`（VACUUM INTO 快照 + 校验 + 保留策略）、恢复（前快照/确认词/回滚）、`IntegrityChecker`。
- **桌面 UI**：JavaFX + FXML + 封存暖系设计系统（base.css / theme-light·dark）；Shell 侧边栏路由、PageLoader 缓存。
- **本地智能分析（第四阶段）**：`intelligence/` —— 8 引擎（anomaly-v1、duplicate-v1、recurring-v1、category-v1、forecast-v1、budget-v1、summary-v1、health-v1），全部经 `AuthorizedAnalysisDataSource` 授权边界；UI 为智能财务中心五标签页 + 首页洞察卡。

## 3. 五阶段完成情况〔源码/Git 与文档已验证〕

| 阶段 | 状态 | 证据 |
| --- | --- | --- |
| 一 稳定性/基础设施 | 完成 | 基线提交链、`FxBackgroundTasks` 等基础设施在产 |
| 二 家庭成员/认证/权限 | 完成 | 标签 `billing-phase2-complete`；Phase2 安全测试在 775 项回归内 |
| 三 桌面 UI 升级 | 完成并封存 | 标签 `billing-phase3-complete`(`f1e7703`) |
| 四 本地智能分析 | **代码封存（标签 `billing-phase4-complete`→`92f4f0d`）**；遗留验收见 §8 | 4A~4F 验收报告七份 + 67 张权限人工验收截图 |
| 五 专业报表/最终交付 | 未开始（未获授权） | 无对应代码与文档 |

## 4. 重要 Git 标签与检查点〔Git 已验证〕

- `billing-phase4-complete` → `92f4f0d`（annotated；对象 `b363920b`）——与交接描述一致。
- `b10eb1e` = 权限验收桌面证据归档；`ca8153b` = 权限走查与缺陷登记——均为纯文档提交。
- 封存后修复链（均在标签内）：`043ce52`(F-01~F-10 加固) → `c047538`(启动隔离) → `7c8814c`(依赖公告闭合) → `92f4f0d`(登录窗口可见性) → `ca8153b`(权限验收文档)。

## 5. 最近自动化测试记录〔文档已验证；HEAD 本身未重跑〕

- 最近一次完整 `mvn -B clean verify`：**783/783**（2026-10-29 11:30 记录于权限验收报告 §8；对应代码为 b10eb1e 的父提交）。
- 本接管轮未重跑：`b10eb1e`/`ca8153b` 两个提交**只含文档与截图**，对测试结果无影响——此为推断，如需"当前 HEAD 实测"可在恢复确认后补跑一次。

## 6. 权限人工验收结果〔文档已验证 + 67 张截图在库〕

- 四身份（A 管理员/B、C 成员/D 访客）合成账本实测：多角色读取矩阵、私人隔离（PRIVATE 哨兵搜索 0 泄露）、B→A 显式授权与撤销（真实二次验证）、CSV 导出无泄露——**所列路径通过**。
- 访客写入提交、成员停用、自然过期、5 分钟边界、并发撤销、后台结果作废——**待补**（报告 §5 明确列出）。
- 全部隔离于 `AppData/Local/Temp/Billing-permission-review-20261029`；无真实账本、凭据或 SQLite 入库。

## 7. PERM-MAN-01 当前状态〔源码已验证：仍存在，未修复〕

- **缺陷链在当前 HEAD 逐行核实**：`RecurringController.onShow()` → `PendingViewModel.reload()` 第 96 行**无条件**调用 `familyFinance.generateDueRecurring(...)` → `FamilyFinanceService:187` `requireWriter()` → 访客 `role().canWrite()=false` → `AccessDeniedException` → Controller 的 catch 显示错误，**`updateOverview()` 等后续刷新被跳过**（规则表 1 条、概览 0 条的不一致即此）。
- **无未记录的修复**：全库无 PERM-MAN-01 相关回归测试；FINAL_ACCEPTANCE 仅登记未修复。
- **现成修复零件**：只读接口 `FamilyFinanceService.pendingRecurringRows(actor)`（authorize 校验活动会话，不要求写权限）已存在——修复只需在 ViewModel 分离"生成草稿（写者）"与"列出待确认（所有可见身份）"，并统一 Controller 的部分失败状态。
- **另一触发点**：`RecurringViewModel.generateNow()`（「立即检查到期」按钮）对访客同样会被拒——该按钮是显式写操作入口，正确做法是禁用或明确提示，而非页面中断。
- **防止复发的回归测试**（修复时应补）：访客登录 → 固定账单页 onShow → 无异常、规则数与概览一致、账本草稿数量不变；写者路径确认/生成功能不回退。

## 8. 尚未完成的验收〔文档已验证——与交接描述一致〕

访客固定账单复验（依赖 PERM-MAN-01 修复）、访客其他只读页与写入拒绝、成员停用、自然 12h 过期、5min 二次验证边界、后台任务中切换/撤销、导入与备份恢复实机复核、大字号全矩阵、Mimosa 覆盖缺口（当前如实登记为 inconclusive/partial）。

## 9. 真实数据库与发行包保护措施〔源码/Git 已验证〕

- 真实账本：`dist\Billing\data\billing.db`（正式入口的数据锚点）——本接管轮**零写入**；上轮记录指纹 `C00D9065…`（2026-10-27），如需可重新只读核对。
- 正式 `dist\Billing\app\billing.jar`：`880DEE921EC0138DAA07FF55CB9D0845A34F372881898C0669E646194DD1E1E2`（封存后已更新为第四阶段完整版——**早于**本接管轮，本轮未再动）。
- 打包脚本数据保护：数据文件夹先移出再放回，绝不删账本。

## 10. 下一步建议与风险

**建议顺序**：
1. **批准 PERM-MAN-01 最小修复**（方案见 §7——只动 `PendingViewModel`/`RecurringController` 的读写分离与状态一致性，`requireWriter` 边界不动，补访客回归）→ 全量 verify → 权限验收复验补项。
2. 补 §8 列出的验收缺口（成员停用、会话边界等）。
3. 第四阶段彻底关闭后，再申请第五阶段（专业报表/最终交付）。

**风险**：
- 权限人工验收报告 §4 边界指出：账户授权 ≠ 交易授权、并发撤销/在途分析竞态未覆盖——已有 Phase4F 的票据式复核机制兜底，但真实并发场景仍待验收。
- 访客可打开「记一笔」空表单（入口可见、提交未验证）——修复 PERM-MAN-01 时应一并核验提交拒绝。
- Mimosa 覆盖 inconclusive：非安全认证，登记照旧。

---

**接管状态：认知恢复完成；未修改任何业务/测试/Schema 代码。暂停等待用户确认下一步（建议：授权 PERM-MAN-01 最小修复）。**
