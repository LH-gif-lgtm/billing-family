# PHASE5 FINAL ACCEPTANCE CLOSURE V3.0 REPORT

> 日期：2026-11-02
> 版本：Billing 2.1.0
> 生产代码 HEAD：`a88e506a166a50cf8d2c833d6dbe5b8a4c84ce18`
> 最终候选：`%TEMP%\Billing-2.1.0-V3-Final-Candidate\Billing`
> **最终评级：B（核心功能可靠；仍有 3 个非 PASS 验收项）**

## 1. 本轮做了什么

1. 复核 Git/候选/测试/33 步矩阵；
2. 用真实 EXE 补齐预算、固定账单、PRIVATE 账单三个 GUI 缺口；
3. 用 Phase 4 标签代码生成隔离旧账本，验证升级兼容；
4. 注入只读数据库、导出冲突、无效备份、数据库头损坏等异常；
5. 复核 ADMIN/MEMBER/GUEST 权限、授权/撤销、会话、打印预览、导出；
6. 全量回归、独立克隆、从最终 HEAD 重建候选；
7. 修正 33 步统计：原表实际 33 行，旧报告 28+3+1=32 漏计 1 项；本轮重新逐项核对。

## 2. 新发现并修复

| 缺陷 | 现象 | 修复 |
| --- | --- | --- |
| 固定账单创建在二次验证过期后失败 | 填完规则后对话框只显示「这项重要操作需要再次验证身份」，没有 PIN 入口 | `RecurringController.openEditor` 先 `ensureRecentVerification()` 再打开对话框 |

## 3. 新发现、未修复

| 问题 | 证据 | 影响 |
| --- | --- | --- |
| Phase 4 `seed-demo` 旧库缺 `resource_access` | 原始 Phase4 seed-demo 库在 2.1.0 只显示现金账户 635.00；3 个账户/其历史不可见 | 使用过该演示命令的旧库存在历史可见性风险 |
| 数据库头损坏后仍显示缓存旧数据 | `v3-queryfail-result.png`：破坏 DB 头、刷新/切页仍显示 12,000/2,176，无错误/重试 | 查询失败状态未闭环；不能断言“绝不显示旧数据” |
| 交易级授权无 GUI | 家庭中心授权资源仅账户/预算/目标；TXN 授权仅服务 API | 账户与交易两个授权维度只完成账户级 GUI |

## 4. F1 33 步

**30 PASS / 3 PARTIAL / 0 NOT TESTED。**

PARTIAL：
- #16 隐私授权：账户级 GUI 通过；交易级仅服务 API。
- #17 撤销授权：账户级 GUI 通过；交易级仅服务 API。
- #32 Phase 4 数据复制：UI-like 合成账本通过；原始 Phase4 seed-demo 缺访问元数据。

本轮关闭：
- #12 预算：GUI 总预算更新 + 分类预算新建；无效金额保存禁用；DB 3000/500。
- #13 固定账单：GUI 新建规则、12 期预览、生成待确认、确认后真实账单 200 元；确认前无真实账单。
- #14 私人账单：GUI 创建 B 私人 33 元账单；admin 列表/报表/CSV/XLSX 均不可见。

详见 `PHASE5_FINAL_GUI_33_STEP_ACCEPTANCE.md`。

## 5. Phase 4 兼容性

**UI-like 合成账本 PASS；原始 seed-demo PARTIAL。**

- Phase 4 代码生成：145 账单 / 4 账户 / 66 分类 / 4 预算 / 3 固定账单；
- 访问元数据完整的副本在 2.1.0：账单 145、账户 4、分类 66、预算 4、固定账单 3，四个账户余额完全一致；
- 报表、CSV、XLSX 正常；
- 原始 seed-demo 库只有 1 条 `resource_access`，2.1.0 只显示现金 635.00。

详见 `PHASE5_PHASE4_COMPATIBILITY_ACCEPTANCE.md`。

## 6. 异常注入

| 场景 | 结果 |
| --- | --- |
| 数据库只读 | **PASS**：登录写入被拒「更新登录状态失败」，DB SHA 不变，窗口可响应 |
| 导出文件冲突 | **PASS**：180 个同名预置文件，导出改名 `_2`，预置 SHA 全不变 |
| 无效备份纳入管理 | **PASS**：拒绝，DB 不变，bad 文件未登记 |
| 数据库查询失败 | **FAIL（未闭环）**：破坏 DB 头后仍显示缓存旧数据，无错误/重试 |
| 损坏备份直接恢复 | NOT TESTED |
| 导出/备份目标不可写 | PASS（上一轮证据） |
| 恢复成功/重启/PRE_RESTORE/审计 | PASS（上一轮证据） |

## 7. 权限审查

- ADMIN：不能自动看 B/C PRIVATE；账户级授权后可见；撤销后立即不可见；
- MEMBER：创建 PRIVATE 账单；本人可见；管理员默认不可见；报表/CSV/XLSX 无泄漏；
- GUEST：只读；写操作被拒；无备份信息；
- 会话过期：真实 5 分钟后保存出现 PIN；错误/取消/正确路径通过；
- 打印预览：退出身份即关闭，不保留旧快照；
- 交易级授权：仅服务 API，UI 未提供。

## 8. 测试与候选

| 项 | 值 |
| --- | ---: |
| 全量测试 | **960 / 0 / 0 / 2** |
| Surefire XML | 105 |
| 独立克隆 `a88e506` | 960 / 0 / 0 / 2，BUILD SUCCESS |
| 候选文件 | 187（186 SHA） |
| app JAR | 31 |
| 体积 | 94 MB |
| EXE SHA-256 | `0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91` |
| JAR SHA-256 | `7ba1b8549155550c0219a21c137b1032cbb22ab10ef178984b9e8f37ec0a1b85` |
| CFG SHA-256 | `b8e92744866521f27801db0c50d1c657c672b9f422bfa94cfb34b12cac973c36` |
| SHA 校验 | 全部 OK |
| 签名 | NotSigned（未伪造） |
| 隔离冒烟 | 登录窗口、error.log 0、正常关闭；CLI check --full 20/34/8/2 EXIT 0 |

## 9. 残余

1. 交易级授权/撤销无 GUI。
2. Phase 4 seed-demo 原始库缺访问元数据；未自动迁移（避免误把无 owner 数据暴露）。
3. 数据库查询失败仍可能显示缓存旧数据，未闭环。
4. 损坏备份直接恢复未测。
5. SQL 计数/FX 帧时间未测。
6. T12 符号链接 NOT TESTED；Mimosa 0 findings 但扫描 partial/inconclusive。
7. 100K 峰值堆 563MB。
8. 正式 dist/tag/push 未执行。

## 10. 评级

**B：核心功能可靠，但仍有未关闭的非阻断验收缺口。**

不是 A：F1 仍有 3 个 PARTIAL；Phase 4 seed-demo 访问元数据风险、查询失败缓存旧数据、交易级授权 UI 缺失。
不是 C：没有账本金额错误、核心权限泄露、备份恢复失败或候选与源码不一致的证据。
不是 D：没有 P0 数据损坏或不可追溯候选。

## 11. 最终发行建议

建议先处理以下之一再申请正式发行：

1. 为 Phase 4 `seed-demo` 旧库提供受控访问元数据修复/说明；
2. 修复数据库读取失败时的错误与缓存失效；
3. 决定交易级授权是否进入产品 UI。

正式替换 `dist/Billing`、创建 Phase 5 标签、push 仍需用户明确批准；本轮完成后停在审批前。
