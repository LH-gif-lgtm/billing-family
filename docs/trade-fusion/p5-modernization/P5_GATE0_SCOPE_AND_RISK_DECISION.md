# P5 Gate 0 最终范围裁定与风险处置

基线：`4ff01528f8dc5a73ca1acdf724f02bccc5d070d0`，分支 `feature/trade-fusion-p4-r1-closure`。本轮只做定向复核、隔离复现、文件服务测试及裁定；不重做 R4，不启动 P5-1。

| 决策 | 结论 |
|---|---|
| 原严格 Gate 0 | **BLOCKED**。保留历史判定；不因缩小功能范围而改为 PASS |
| 安全门禁 | **BLOCKED**。确认有跨仓母单元数据披露（B1）；另有工具、Windows 链接及导出边界的证据缺口 |
| P5-1 隔离设计和 UI | **仅纯隔离范围具备条件，待另行启动授权**。使用合成数据和默认拒绝的替身，不依赖实际账本或受影响的读取实现 |
| P5 敏感数据读取、统计、钻取及导出 | **仍禁止接入真实数据或上线**；B1 修复并复验后，再按相应边界重新批准 |
| 生产迁移、更新正式包及发行 | **仍禁止**；不因 P5-1 隔离工作或局部替代证据放行 |

## A. 已满足本次准入范围的能力

- **现有会计页面**：Gate 0 只看商贸工作台的已过账凭证列表及权限拒绝。R2 的真实 Stage 已覆盖管理员、授权成员、同会话撤权及无会计权限。重新核对了 `TradeWorkbenchController.accounting → TradeWorkbenchReadService.postedVouchers → TradeReadAccess.read → TradeAuthorizationService.requireBound → TradeVoucherRepository.findByStatus("POSTED", limit)`，列表只显示最近 50 张，受 `REPORT_FINANCE/BROWSE` 约束。页面无凭证明细、来源穿透和报表导出入口；不能据此称整个财务授权域已认证。
- **基础 Windows 原生保存**：沿用 R2 的真实窗口验收（保存、取消、单仓、不披露成本、保存框打开时撤权）。本轮没有重新操作系统窗口，也不把下面的服务测试当成 OS 验收。
- **库存 CSV 文件服务**：在隔离 Windows 文件系统和临时 SQLite 上，以真实文件条件触发 I/O，4 项新用例均通过。成功覆盖得到完整 CSV；非法父路径不创建文件；非空目录占用目标路径时，原内容不变、已暂存 CSV 被清理、未记导出成功；已存在目标被 Windows 文件共享模式禁止删除时，原内容保持且无残留临时文件。没有改动生产实现。
- **已核对的主要读取边界**：订单与退货的授权 SQL 在分页/计数前约束仓范围；资金、凭证走各自的模块读取权限；库存导出核对当前会话、`DETAIL∩EXPORT` 并单独遮蔽成本。专项中无会话、冒用、撤权、新仓默认拒绝与成本筛选相关用例通过。**这不覆盖 B1 的流水关联字段。**

## B. 已证实安全缺陷，必须先修复

### B1 — 库存流水泄露不可见的调拨母单标识（P1，机密性中等；不豁免）

实际复现：合成账本先建立 A→B 调拨及完成出入库，以只获得 A 仓 `DETAIL/LEDGER` 的已绑定成员读取。直接调用 `TradeInventoryOperationService.requireVisible(reader, parentId)` 拒绝；同一身份读取 A 仓的 `TradeInventoryLedgerService.ledger` 时，实际返回 `parentDocumentNo=AL-202611-00001` 和 `sourceDocumentId=2`。工作台流水对话框直接绑定 `来源母单` 列，无需构造 SQL、篡改数据库或取得 B 仓权限。合成标识不是用户数据。

调用链：`TradeActionDialogs.inventoryLedger → TradeInventoryLedgerService.ledgerScoped → TradeInventoryLedgerRepository.ledger → v_inventory_ledger`。服务校验本地流水仓，但 V17 视图的母单关联没有按该身份约束两端仓；行映射返回母单编号及源 ID，成本遮蔽也保留这些字段。与母单详情的双仓检查不一致。影响是未授权单据存在性和关联标识，不是已证明的跨仓整单、金额、成本泄露或写权限绕过。对高敏业务应按数据分级复评。

处置：**不能风险接受**。在修复前不得将该流水入口接入新的真实数据界面、报表、下钻或导出；原入口仍存在，本轮未将其禁用。修复方向是在现有服务/查询层独立授权关联对象，不改 V17 迁移：对单仓继续返回其有权看的本地数量流水，移除不可见关联的母单编号、源 ID，并检查质量和 SKU 卡片等同类穿透；两仓都有权时保留正常信息。复测需覆盖 A-only、B-only、双仓、会话内撤权及真实流水列；断言数据层也不能从源 ID 或计数反推。负例只在隔离副本执行，未将失败测试放进主工作区测试套件。本轮未修改产品逻辑。

## C. 只可凭替代证据及明确批准作有限风险接受

未执行任何风险豁免。以下范围只适用于不含真实数据、且不能调用生产敏感入口的 P5-1 工作；不代替安全门禁。

| 事项与等级 | 影响与可利用/触发条件 | 已做补偿、剩余风险及复测 |
|---|---|---|
| Mimosa 跨文件覆盖不足：安全保证缺口，中；不是一个已证明漏洞 | 动态派发、JavaFX 回调、权限/SQL 跨文件路径可能漏报，影响无法证明的入口 | R2 原始工件 644/644 解析，`partial / inconclusive / callEdges=0`，三个封印工件哈希一致。公开 MCP/CLI 的 deep 与 focus 没提供本机可用、可证明完整 Java 路径的能力。以 JDK 字节码和源码分支、SQL 参数追踪、真实负例补充（见附录）。不宣称全路径或污点覆盖；实数据接入前对新增调用链及 B1 修复重新验证 |
| 两个 Windows 文件符号链接用例：中；可写备份目录且导向外部时潜在高影响 | 迁移重定位可能接纳目录内/外的链接，即使内容 SHA 一致也不能当作安全；需要能布置链接、存在待重定位记录，后续恢复仍另有授权和路径校验 | 原用例本机 **2/2 NOT_VERIFIED**。Win32 在新临时目录用 flags 0 与 2 均报 1314，当前令牌无 `SeCreateSymbolicLinkPrivilege`，未见启用 Developer Mode 配置，未发现现成可用的独立 Windows guest。补证：`isSymbolicLink`、`isRegularFile(NOFOLLOW_LINKS)` 在哈希和记录更新之前；路径穿越、目录、错误指纹等 22 项相关备份测试通过。不能代替真正链接及竞争条件测试。生产继续冻结；在已配置特权的独立 Windows VM/CI 原样重跑两项，要求 0 skip、两个目标均保持不变 |
| 原生保存异常：中；平台文件语义和异常清理缺口 | 真实保存框的覆盖确认/拒绝、ACL、共享锁、卷差异可影响是否提交；临时文件已有敏感内容时，删除也失败可能留下数据。读取复核与原子提交之间没有承诺跨进程原子撤权 | 本轮以 Windows 真实文件服务验证正常覆盖、不可用父路径、禁止删除的文件锁、提交 I/O 失败和清理成功。不是 OS 覆盖确认测试，不覆盖磁盘耗尽、删除本身失败、SMB/reparse 目标或多进程撤权。当前实现保留原错误并吞掉清理 I/O 失败；真数据输出前需限定受控本地目录、验证失败残留处置和发布时授权，不得把文件服务测试冒充 OS 交互 |
| Hook `scanner_enobufs`：中，属于自动阻断失效风险 | 依赖自动门禁时，大批输入/输出或扫描入口异常可能使变更未被有效审查 | 历史错误保留。当前 checkout 的实际 `.git/hooks` 只有样例，未配置有效 `core.hooksPath`，厂商 status 列出两个名字并不等于已安装。仅在临时仓库安装同版厂商原生门禁：strict，安全样本退出 0，故意的 SQL 注入样本退出 2；证明小输入可阻断，**不证明历史 ZCode 入口/大批量已恢复**。已在隔离源快照执行分批 CLI 和人工裁定。之后须由同一入口用原始触发规模实测并证明基础设施错误能阻断；不可删 Hook 或关闭检查 |

Windows 权限依据：[Microsoft CreateSymbolicLinkW](https://learn.microsoft.com/en-us/windows/win32/api/winbase/nf-winbase-createsymboliclinkw)。覆盖语义依据：[JDK 21 Files.move](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/nio/file/Files.html)；`ATOMIC_MOVE` 下已有目标是否可替换取决于实现，本机结果不外推到其他文件系统。

## D. 移出 Gate 0 的未开发功能

正式试算平衡、损益、现金流、可选报表/日期、专业报表设计器及其新增钻取和导出属于 P5。既有 Service 存在不等于对应桌面产品已交付。此次范围裁定不删除功能、不改变既有个人账本报表，也不把没有入口的专业报表当作前置失败项。

## 有限 P5-1 边界

另行启动后，可以在隔离模块或分支上开发工作台布局、主题、字号、键盘导航、空态/失败/拒绝态、角色视图和 JavaFX 样式组件；用固定合成数据与默认拒绝的假接口，验证在身份切换时清空展示状态。测试过程不加载正式启动器或真实账本。不得连接生产 Service、Repository、数据库、权限缓存或文件导出入口；不得开通真实报表读取、汇总、明细、下钻、导入/导出、写入、迁移、打包或发布；不得把 mock 测试当成真实安全验收。本轮没有开始 P5-1。

## 复核证据与重放

- 历史依据：[R2 判定](p5-0-r4-closure-r1/P5_CLOSURE_GATE0_FINAL_DECISION.md)、[原生保存证据](p5-0-r4-closure-r1/P5_CLOSURE_NATIVE_EXPORT_REPORT.md)、[Mimosa R2 原件](p5-0-r4-closure-r1/evidence/mimosa/head-d8f9995-r2/coverage.json)。历史全量 1288 项、1268 通过、20 跳过，**本轮不重跑**。
- 本轮在新临时副本执行 `mvn -o -B "-Dtest=InventoryLedgerTest,BackupPathMigrationReconciliationTest" test`：库存 24/24；备份 22/24，两个符号链接跳过。合计 48 项、46 通过、0 失败、0 错误、2 跳过，BUILD SUCCESS。另一次 B1 独立探针 1 项失败，原因是授权拒绝母单详情后仍读到了母单标识，不能计入上述成功结果。
- 新通过的 4 项：`exportReplacesExistingFileWithCompleteCsv`、`exportIoFailureBeforeStagingLeavesUnwritableParentUntouched`、`exportMoveIoFailurePreservesDestinationAndCleansStagedCsv`、`exportCannotReplaceFileLockedAgainstDeletion`。未通过实测的原用例：`t12InternalSymbolicLinkWithMatchingShaIsRejected`、`t12ExternalSymbolicLinkWithMatchingShaIsRejected`。
- B1 重放：在基线的 `InventoryLedgerTest` 夹具中，以管理员查询 `inventoryOperationService.search(operator, TRANSFER, null, true, 0, 20)` 得母单 ID，切换 `readerSessionValue`，断言 `requireVisible(reader,id)` 拒绝；取 `inventoryLedgerService.ledger(reader, sku, wh1, null, "TRANSFER", null, null, null, 0, 20).rows()`，断言有本仓流水但所有 `parentDocumentNo()` 和 `sourceDocumentId()` 都为空。实测最后的断言失败。
- 跨文件补证：对上述隔离编译产物运行 `javap -p -c -classpath target/classes`，分别核查工作台、`TradeReadAccess`、`TradeAuthorizationService`、订单/退货/库存 Service 与 Repository。实见调用指令包括 `postedVouchers`、`TradeReadAccess.read`、`requireBound`、`SecuritySession.requireCurrent`、`searchVisible/countVisible/findVisible`、`searchReturns/countReturns`、`TradeInventoryAccessService.readStable`、`ledger/overviewPage`、`Files.createTempFile/move/deleteIfExists`。回调、短路、成本遮蔽、SQL 的参数与关联字段以源码跟踪确认，不把调用指令本身等同于授权证明。
- Hook/扫描实测：Mimosa ZCode 插件 1.0.3，独立 CLI `scan … --json-batch --no-triage --no-ignore-comments --fail-on high`，12 个文件分 4 批，每批 3 个，退出码 `0/0/2/2`。最后两批对 14 个 SQL 调用点给出 28 条成对高危提示。逐点复核：库存仓储 129/206/243/273 为 SQL 字面量；单据仓储 451/471/509/540 为常量 SQL 片段拼接、569 为字面量；订单仓储 86/162/199/245 为常量范围拼接、371 为常量 UPDATE 拼接。外部值通过 `setLong/setString/setInt` 等绑定，不进入这些 SQL 语法字符串；这 14 处的 SQL 注入链不成立。故意注入的独立样本则被 strict 原生 Hook 和 CLI 均以退出码 2 阻断。不存在据此关闭规则、删除 Hook、改失败模式或宣称完整覆盖的操作。
- 保护资产复核：正式文件 6/6、旧原件 112/112 SHA-256 一致；根日志 31/31 数量一致。未连接真实账本，未改成本、Schema V17、正式发行包或保护资产。没有重置、清理、推送或移动标签。
