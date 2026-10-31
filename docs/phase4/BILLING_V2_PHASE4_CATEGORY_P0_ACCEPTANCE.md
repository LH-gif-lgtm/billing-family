# Billing V2 分类权限 P0 定向修复与验收记录

日期：2026-10-30。对应缺陷：`PERM-P0-CATEGORY-01`。

## 1. 当前状态与授权

- 分支：`phase4-local-intelligence`；HEAD：`acc65e324fd3ff4cd3c91dcdae8b89c5f27ac064`。
- 本报告对应 **HEAD 加未提交修复**，不是上述提交已经包含修复。
- 正式标签 `billing-phase4-complete` 仍指向 `92f4f0de654216a1c243fbe4d3ca963086002985`，未移动。
- 用户最终架构决定：**当前 V2 只有家庭身份模式**。管理员、普通成员可维护分类；访客只读；未登录、已退出、过期、撤销、停用均不得写入。不存在合法匿名分类写入入口。
- 不新增运行模式配置、测试后门或跳过检查开关。不修改 Schema、历史迁移、审计身份 P1、智能算法或正式发行包。
- 两项新增阻断（null 会话放行、排序缺少守卫）已完成代码修复，自动化回归通过。**三身份桌面复验尚未全部完成，不宣布最终验收通过。**

## 2. 五个写入口及调用链证据

生产装配只有 `AppServices.create → new CategoryService(..., securitySession, authentication)`。
UI 路径为 `CategoriesController → CategoryViewModel → CategoryService → CategoryRepository`。

| Service 方法 | Repository 写入 | 授权检查 |
|---|---|---|
| `create` | `insert` | 入口获取有效当前身份及可写角色；事务前后复查原身份 |
| `update` | `update` | 同上，含改名、排序参数及图标 |
| `deactivate` | `update`（本人选定分类及子分类） | 同上，保留整棵树停用语义 |
| `activate` | `update`（本人选定分类及子分类） | 同上，保留父级及恢复语义 |
| `updateSortOrder` | `updateSortOrder` | 同上，补齐原遗漏路径 |

`requireCategoryWriter` 使用 `SecuritySession.requireCurrent`，不存在 `session == null` 放行分支。操作保存当前会话及 generation；`requireSameWriter` 检查 generation、当前会话一致性、认证服务中的会话有效性和数据库中的当前可写角色。

事务取得写锁后再检查、写完返回前再检查，失效异常由现有事务管理器回滚。旧身份排队的任务不能借用切换后的新写者继续执行。没有声称本轮已重构全局会话/事务提交为一个跨模块原子操作。

检索 `src/main/java` 的分类 SQL 与 Repository 调用，当前只有以上五个 Service 持久化入口；没有其他重载、删除或批量公开写入口。Repository 是底层持久化实现，不是带身份的业务 API，不宣称任意进程内直接 SQL 被本修复隔离。默认分类由现有迁移 SQL 初始化，未新开免验证 Service 通道。

UI 五个写按钮叠加角色禁用；动作执行前再次复查；身份清理事件立即禁用旧页面；显示中的页面定期检查失效身份。服务层仍独立检查，不依赖按钮是否禁用。

## 3. 修改范围

产品代码仅三项（其中包含接手时已有改动）：

- `src/main/java/com/billing/service/CategoryService.java`
- `src/main/java/com/billing/app/AppServices.java`
- `src/main/java/com/billing/ui/category/CategoriesController.java`

新增/扩展测试：

- `src/test/java/com/billing/security/CategoryAuthorizationTest.java`：23 项。
- `src/test/java/com/billing/ui/CategoryPageRoleGatingTest.java`：6 项。

测试夹具适配：`Phase4CAuthorizationTest`、`Phase4DPerformanceTest`、`Phase4DSummaryHealthTest`、`Phase4FAnalysisRevisionTest`、`ServiceTestBase`、`TxnUiViewModelTest`、`ViewModelTest`。通过已有认证服务建立合成身份，再 `switchTo` 当前身份；不同分析身份使用对应真实会话。不 mock 授权、不放宽原业务断言。

原 15 项分类测试保留覆盖；其中“无会话等同合法非家庭模式”的旧假设按本次明确决定改为“全新 V2 未登录五类写入全部拒绝”。在此基础上新增 14 项，总计 29 项。没有删除测试换取通过。

## 4. 自动化验证

| 验证 | 实际结果 |
|---|---|
| 分类权限服务测试 | 23 项，0 失败、0 错误、0 跳过 |
| 分类页面角色测试 | 6 项，0 失败、0 错误、0 跳过 |
| C/D/F 与分类相关专项（夹具修正后） | 113 项通过，独立命令，不与完整回归相加 |
| 最终 `mvn -B clean verify` | **822 项，0 失败、0 错误、0 跳过，BUILD SUCCESS** |

最终完整运行结束时间：`2026-10-30T17:33:02+08:00`，耗时 2:23。从当前 `target/surefire-reports/TEST-*.xml` 84 份报告重新汇总，结果与 Maven 输出一致。793 项旧基线 + 本轮29项 = 822，不将不同命令结果叠加。

真实迭代记录：首次相关专项因夹具的分析 actor 与当前会话不一致失败；修正为真实身份切换后通过。首次完整回归 822 项出现1失败、1错误，均定位到 `ViewModelTest` 没有建立认证会话；仅补齐夹具后重新完整运行通过，未弱化断言。

覆盖：访客五类写入拒绝且分类完整行及审计行不变；未登录、退出、撤销、12小时固定时钟过期、成员停用、角色降级；管理员/普通成员五类合法操作；系统分类保护、父子联动；排队期间退出/撤销/切换写者；旧 UI 页面身份失效与切换禁用。

排队测试使用现有写锁及可控同步，不用随机 sleep。固定时钟的12小时边界测试不是自然等待12小时人工验收。

## 5. 真实桌面复验（独立于自动化）

> **状态说明（归档时补充）**：本节为首轮桌面复验记录，**仅完成管理员 A**；表中 B/D 两行"待桌面复验"为首轮时的真实状态，已被 5.1 续轮证据覆盖（首轮历史行保留不改）。当前最终状态：**三身份桌面复验全部完成，分类 P0 定向验收通过**（见 5.1 与第 7 节）。

全新现场：`C:/Users/L.L/AppData/Local/Temp/Billing-category-review-20261030/live`，新建 SQLite、合成管理员A/成员B/访客D及随机测试凭据。凭据不进入本报告或截图目录。原 P0 现场未打开、未改写。

运行的是本轮 `target/billing.jar` 的副本及当前 Maven 解析依赖，不是正式 dist。SHA-256：`C9760E52C28679490B5982BDFDE69B8C2294FD63AD7ABFB1BF855A373B66802B`，构建与隔离副本一致。

物理屏幕2560×1600，窗口 Windows DPI144（150%），实际客户端截图2228×1364像素。截图为无遮挡窗口物理区域，非 Stage 静态渲染，不据此声称覆盖所有尺寸/主题。

| 身份/步骤 | 实际结果 | 证据 |
|---|---|---|
| A 输入测试凭据登录，点击分类导航 | 成功；68个分类，写入口可操作 | `05-admin-category.png` |
| A 新增一级分类 | 成功，实际名称 `P-A-Root`，新增 ID206；69个分类 | `06-admin-create-dialog.png`、`07-admin-created.png` |
| A 选择新分类并改名 | 成功改为 `A-Renamed` | 停用确认弹窗显示该新名称 |
| A 停用该分类 | 成功；ID206变为INACTIVE | `10-admin-disable-dialog.png`、数据库检查点 |
| A 恢复该分类 | 成功；ID206变回ACTIVE | `11-admin-reactivated.png`、数据库检查点 |
| B 合法写入 | **待桌面复验**；服务层测试已通过，不替代真实操作 | 尚无 |
| D 只读、写按钮禁用及数据库不变 | **待桌面复验**；服务层/UI测试已通过，不替代真实操作 | 尚无 |
| 桌面排序 | **无法覆盖：当前 UI 没有排序控件**；“改名 / 排序”只改名，排序值保持原样 | Controller/VM源码核对；服务排序由自动化验证 |

管理员步骤完成后测试窗口被最小化，安全检查在点击前拦截了操作。为避免与用户桌面操作冲突已暂停桌面点击，并请求允许继续占用前台。上述待测不能写成通过。

截图与可复核汇总：[category-p0-20261030](../screenshots/category-p0-20261030/)。`evidence-summary.json` 含每份测试 XML 的计数/哈希、构建日志尾部及哈希、截图哈希、合成分类行变化，不包含身份凭据、会话表或数据库文件。

### 5.1 续轮：成员 B 与访客 D 桌面补验（2026-10-30 夜 / 10-31 午，ZCode 执行）

同一 `live` 隔离账本与同一 jar（`C9760E52…`）继续使用；启动方式 `java @app.args`（GPT 首轮同款）。首轮桌面会话被外部终止（无正常关机日志、无写入），续轮前复核基线摘要零漂移后重启。B/D 段截图 `13-43`、`46-51`（连续编号接首轮；其中一张误拍到用户桌面已删除，恢复操作以 DB 审计行 16 为准）。

| 身份/步骤 | 实际结果 | 证据 |
|---|---|---|
| B 输入测试凭据登录 | 成功；总览按成员 B 身份渲染 | `13-b-login-members.png`、`14-b-main-after-login.png` |
| B 分类页：写按钮可用 | 新增一级分类（主按钮态）/新增子分类/改名排序/停用 全部可点 | `15-b-category-page.png` |
| B 新增一级分类 | 成功，ID207 `成员测试分类`；分类概览 69→70（支出 57） | `16-b-create-dialog.png`、`17-b-create-typed.png`、`18-b-created.png` |
| B 改名 | 成功改为 `成员测试分类改` | `31-34-b-rename-*.png`、`34-b-renamed.png` |
| B 停用（含一次目标核对） | 首次点击时确认框目标为「工资」（改名后重载把选中重置回首行）——**立即取消，未产生写入**；重新用鼠标点选目标行后确认框正确显示「成员测试分类改」，确认停用成功 | `35/37`（目标错误已取消）、`39/40`（正确目标） |
| B 恢复 | 成功；ID207 变回 ACTIVE | `42/43/44`（首次点击因选中重置未生效）、`45-46`（重选后成功） |
| B 排序 | **UI 无排序入口**（"改名 / 排序"仅改名；`updateSortOrder` 注释称拖动调用但拖拽未实现） | Controller/VM 源码核对；排序守卫由自动化覆盖（`guestSortingAndAllOtherWritesLeaveDatabaseUnchanged`、admin/member 五写用例） |
| D 输入测试凭据登录 | 成功；总览按访客身份渲染 | `50-d-main-after-login.png` |
| D 分类页：只读可见 | 分类树 70 项完整可见（含 成员测试分类改），页面无异常 | `51-d-category-readonly.png` |
| D 写按钮全部禁用 | 新增一级分类/新增子分类/改名排序/停用/恢复 五个按钮全部灰化（与 B 的可用态对照） | `51-d-category-readonly.png` |
| D 数据库对照 | B 段后 vs D 段后：`category` 与 `audit_log` 摘要**逐字节一致**（零写入、零审计）；`auth_session` +1（D 登录新会话，白名单内）；`credential` 无失败计数变化 | `desktop-after-B.json`、`desktop-after-D.json` |

后端直调拒绝（授权书第五节"后端拒绝与 UI 禁用分别证明"）由自动化承担并独立记录：`CategoryAuthorizationTest` 23 项（含未登录五写全拒、吊销/过期/停用/降权四类失效会话拒绝、事务内身份复查），`CategoryPageRoleGatingTest` 6 项 UI 绑定断言；桌面轮不重复构造该场景。

新增 UX 观察（非缺陷，供产品参考）：写操作后的 `reload()` 会把表格选中重置回首行，而确认框如实显示目标分类名——本轮两次在确认框发现目标不符并及时取消，确认框的"显示目标名"设计避免了误写。

## 6. 数据库变化摘要

### 6.1 首轮检查点（管理员 A 段，历史记录）

| 检查点 | 分类数 | 审计行数 | 账单数 | 账户数 |
|---|---:|---:|---:|---:|
| 桌面操作前（新建合成账本） | 68 | 7 | 0 | 1 |
| A登录并创建分类后 | 69 | 9 | 0 | 1 |
| A改名并停用后 | 69 | 11 | 0 | 1 |
| A恢复后 | 69 | 12 | 0 | 1 |

增量是首轮 A 的合法操作及登录审计；首轮时"访客/失效会话的零分类与零审计写入"仅有独立测试库自动化断言，桌面数据库对照当时待补——**已由 6.2 续轮对照补齐**。

### 6.2 续轮检查点（B/D 段，最终）

| 检查点 | 分类数 | 审计行数 | 账单数 | 账户数 |
|---|---:|---:|---:|---:|
| 桌面操作前（新建合成账本） | 68 | 7 | 0 | 1 |
| A登录并创建分类后 | 69 | 9 | 0 | 1 |
| A改名并停用后 | 69 | 11 | 0 | 1 |
| A恢复后 | 69 | 12 | 0 | 1 |
| B创建并改名后（续轮） | 70 | 14 | 0 | 1 |
| B停用后 | 70 | 15 | 0 | 1 |
| B恢复后 | 70 | 16 | 0 | 1 |
| **D 登录并浏览分类后** | **70** | **16** | **0** | **1** |

B 段增量为 4 条合法操作审计（CREATE/UPDATE/DEACTIVATE/ACTIVATE，audit_log id 13-16，全部 target 207）；**D 段增量仅 auth_session +1（登录会话轮换），`category` 与 `audit_log` 在 D 会话前后摘要一致——访客桌面会话零业务写入、零成功审计记录**。分类行级内容另见 `desktop-baseline.json` / `desktop-after-B.json` / `desktop-after-D.json`（行数+SHA-256 摘要）。

## 7. 保护与剩余事项

- 正式 `dist/Billing/app/billing.jar` 只读哈希前后均为 `2045DF44A0B842F43CE512061E0133A94F306A7488A69B0BF8CB2688A6B6CFB5`；未启动、未替换正式包。
- 未打开真实用户账本/PIN；原始 `Desktop/billing-acceptance` P0 数据库保留。没有为了声称未变而额外打开真实账本。
- Schema V2及迁移、算法、依赖均未修改。没有新 Git 提交，已有标签不变。
- 本次文件清单复查共25项（11项已跟踪修改、14项未跟踪文件，含6张截图及汇总）；`git diff --check` 退出0，仅有既有换行格式提示。清单无数据库/WAL/SHM、备份、日志、凭据文件、dist或迁移改动。归档仅保留合成分类数据及测试计数/哈希，随机桌面测试凭据仍在仓库外临时目录；这不是全仓库安全扫描通过声明。
- 分类新修复自动化范围内未发现新的阻断；B/D 真实桌面证据已于续轮补齐（本文件 5.1 节），**PERM-P0-CATEGORY-01 的修复与三身份桌面复验全部完成，待用户最终确认后归档**。
- 桌面排序入口缺失是既有能力/文案差异，本次不新增功能。须由用户接受服务层排序证据或另批 UI 范围，不能伪报桌面排序通过。
- 审计身份 `local` P1、其他已登记写路径审计事项、长时间自然会话、后台授权撤销人工专项及安全扫描覆盖限制均未在此轮关闭。分类测试通过不等于整个产品权限全面验收通过。

当前结论：**代码及自动化修复通过，真实桌面验收部分完成；暂不宣布 P0 最终人工验收闭环，等待补齐。未经批准不提交 Git。**
