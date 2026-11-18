# 最终验收（当前）

总体状态：**INCOMPLETE**。
最近检查点：**2026-11-16 V4.0**——报表正确性 29 项；p5 全模块 **204/0/0/0**（含 25 数据集隔离适配）；
现代数据集浏览器/统一隔离入口真实 Stage 25 集；运行时切换 **Temurin 21.0.13+9**；
ZIP 候选 `21386f6b…`（201 项，三次构建同哈希），`PORTABLE_DEPLOYMENT_VERIFIED`；CVE 计划触发实测。
正式数据/正式发行仍未批准。

最新检查点（2026-11-18 V6.1 可用性补丁）：source `5e9ce93`，ZIP `465a1d77…`（206 项），
JAR `b4d3a7a9…`；正式全量 1350/0/0/23；字号 150–200%、弹窗放大、登录小屏适配、
库存权限自动 PIN 验证已完成。总体状态仍以本文件下方验收条件与 D/B/E 决策为准。

| # | 验收条件 | 当前状态 | 证据与阻断 |
|---|---|---|---|
| 1 | 普通 Windows 用户无需开发环境安装、登录、离线使用 | PARTIAL | 便携 ZIP 双部署（最新 HEAD 候选）：首次登录、145 账单、重启、备份恢复、B 部署 0 账单隔离；扩展：A2 同版本替换、导出 144 行/BOM、中文/空格路径、坏 data.dir exit 5 无回退；MSI 生命周期未验 |
| 2 | 正式入口提供融合后的家庭与商贸产品 | PARTIAL（dev-only 统一入口） | 正式 Launcher 已有家庭应用；`UnifiedIsolatedApp` 在隔离 SQLite 上同 Stage 提供商贸 FXML+财务分析+25 数据集；正式产品接线仍受 Gate 0/B1 阻断 |
| 3 | 家庭记账/账户/预算/储蓄/共享隐私 | PARTIAL | 正式应用既有实现与 1297 回归；家庭 GUI 未在融合入口重新验收 |
| 4 | 采购/销售/退货/调拨/盘点/收付款/核销/冲正持久化 | PARTIAL | 正式 GUI E2E 18 项通过（采购/销售/退货/质量/退款/核销）；融合 UI 未验收 |
| 5 | 库存/资金/成本/应收应付/凭证/报表一致、无部分记账 | PARTIAL | GUI E2E 覆盖核心业务；统一报表 4 Tab；**25/25 数据集隔离适配**（19 完全正式+6 保守参数，dev-only）；正式产品数据接入仍受 Gate 0 阻断 |
| 6 | 正式授权与 Windows 多用户隔离 | PARTIAL | 合成安全矩阵、五端口失败关闭；G0-2 符号链接管理员 2/0/0/0 已 PASS；多 Windows 用户 NOT_VERIFIED |
| 7 | 报表/智能库存接正式业务数据并符合政策 | PARTIAL（隔离） | 25 数据集隔离适配完成；6 决策集使用固定保守参数并标注数据不足（Q9）；正式产品源未配置（失败关闭维持）；D-08～D-11 已批并正式实现 |
| 8 | 备份恢复/损坏拒绝/中断保护/路径安全/回滚 | PARTIAL | R15-01 65 项；G0-2 两项符号链接已管理员 PASS；候选 CLI 损坏拒绝/有效恢复；便携损坏实时库 exit 2 文件保留、恢复 145；**UI 备份/恢复真实窗口 E2E + 存储故障注入（真实 ACL 拒绝/SQLITE_FULL）3/0/0/0 已完成**（V3.1-D1） |
| 9 | 真实样本迁移、预演、持久化、幂等、回滚、对账 | `OUT_OF_CURRENT_RELEASE_SCOPE / USER_APPROVED` | 合成迁移 + 预演 + 生成 Jet 只读解码能力保留；真实迁移移出当前发行范围；空白账套/期初建账转入必选功能；期初写入 `ISOLATED_VERIFIED`（合成 SQLite；含期初后采购/销售/收款闭环），正式 UI/数据准入待批 |
| 10 | 安装/重启/升级失败回滚/卸载保留/重装 | PARTIAL | app-image 生命周期通过；便携同版本替换（升级形状）通过；MSI 真实 2.1.0→2.1.1 升级/回滚 NOT_VERIFIED |
| 11 | 全量回归、GUI、Windows、安全、性能验收 | PARTIAL | 正式历史 1328；p5 全模块 204/0/0/0；报表 29；真实 Stage 25 集；隔离控制通过；OSV 25/0/0；Hook 已替换；真实多用户/DPI 未验 |
| 12 | 财务政策、补偿控制、真实数据与发行批准 | NOT_MET | D-08～D-11 已选并隔离实现（APPROVED_ISOLATED，正式会计待验）；G0-1、发行未批准；G0-2 已 PASS；新安全方案方向已批；Hook 已替换；正式准入待批 |
| 13 | 用户说明、恢复手册、迁移/发行说明、源码、依赖、构建、校验 | PARTIAL（候选文档齐全） | CANDIDATE_USER_GUIDE、CANDIDATE_RELEASE_NOTES、R12_MDB_READER_REPORT、依赖评审、构建/校验脚本、候选哈希；最终产品手册待正式发行 |
| 14 | 候选与已验收源码对应、可按记录重建 | MET（候选范围） | 最新候选 payload sourceCommit `024cce3`（后续仅文档/证据；jar `92e3a831…` 未变），ZIP `21386f6b…`，201 项；**ZIP 在重新 jpackage 后仍三次同哈希**（跨 app-image 可重现修复）；`PORTABLE_DEPLOYMENT_VERIFIED` |

## 结论（V4.0）

- 工程侧授权范围内任务已完成：报表正确性、25 数据集隔离适配、现代 dev UI、Temurin 运行时、
  ZIP 候选与可重现修复、许可证声明、证据封印。
- 仍不满足 FINAL_PASS：正式产品 UI/正式数据（C）未授权；多用户/DPI 未验；
  6 决策集参数待政策；素材来源待确认；Mimosa/G0-1 历史未关闭；正式发行未批准。
- G0-2 PASS 维持；Gate 0 仍 NOT_APPROVED；B1 PENDING；FORMAL_ACCESS DISABLED；
  FINAL_RELEASE PENDING_USER_APPROVAL。

## V5.1 独立审计更新（2026-11-17）

- 候选：ZIP `e32d7e87…`（201 项，75 607 560 字节），sourceCommit `51af658`，
  正式源码等价 `1f3ffa8`（`src/main+pom` 差异 0）；JAR `92e3a831…`；Temurin 21.0.13；Schema v17。
- 测试：正式模块 1329/0/0/23；真实窗口 GUI 21/0/0/0；现代 reactor **340/0/0/0**；
  formal-isolated 56/0/0/0；ZIP 载荷冒烟 exit 0。
- 真实性：最终 JAR **0 个**现代工作台/25 数据集/决策中心类；正式导航无这些入口；
  现代能力仅隔离候选；不得冒充正式产品。
- 修复：包内过时用户指南已重写并重建候选；D49-01/D49-02 已修。
- 新风险：F-V51-01 恢复中断窗口（P2，原库保留、人工可恢复；启动守卫需 C）。
- 残余：真实双用户/混合 DPI/打印自动化/长时/磁盘满未验；Q7 素材、Q9 参数、C/D/E 未批；
  G0-1 BLOCKED；R7-EXC-001 待批。
- 最终：`RELEASE_CANDIDATE_PARTIAL`；工程完成不等于发行批准或真实数据授权。

## V6.0 终局工程更新（2026-11-17）

- 恢复：状态机/staging/启动守卫落地；主库缺失有 `.replaced_` 时不再创建空账本；守卫 8/0。
- 现代工作台：正式导航 + 正式 JAR（17 类/2 FXML）；25 数据集、智能库存、专业报表同入口；
  ZIP 冒烟页加载 PASS；25 集正式上下文 run/export PASS。
- 候选：ZIP `468add90…`（206 项），JAR `d247724e…`，sourceCommit `0eec14b`，Temurin 21.0.13，
  Schema v17；两次构建逐字节一致；243 哈希 provenance 0 失败；双部署/Unicode/恢复/损坏拒绝 PASS。
- 测试：正式 **1342/0/0/23**；现代 reactor **340/0/0/0**；GUI 21/0；真实打印 1/0（5 页 PDF）。
- 合规：37/37 依赖与运行时许可 OK；13 PNG 用户确认 ChatGPT 生成（哈希冻结）；OSV 0 漏洞。
- 状态：`ENGINEERING_COMPLETE`（当前授权范围）/`RELEASE_CANDIDATE_PARTIAL`；
  `FORMAL_USER_DATA_ACCESS=DISABLED`；`FINAL_RELEASE=PENDING_USER_APPROVAL`。
- 阻塞：真实第二 Windows 用户（用户不提供）、G0-1、R7-EXC-001；混合 DPI/1h-3h 长时/磁盘满 NOT_VERIFIED。

## V6.1 最终审计更新（2026-11-17）

- 十项审计完成；修复撤权旧成本/迟到计算、数据集分组初始化、手册导航组名。
- 候选：ZIP `b505f475…`、JAR `1db8b956…`、source `57da5be`；两次构建一致；243/0 provenance。
- 测试：正式 1347/0/0/23；现代 341/0/0/0；GUI 21/0；恢复 12/0；25 集 8/0；打印 1/0；
  1h 稳定性 57 844 轮/31MB/线程 5；OSV 0；许可 37/37。
- 状态：ENGINEERING_COMPLETE / FINAL_AUDIT_COMPLETE / RELEASE_CANDIDATE_VERIFIED /
  READY_FOR_MANUAL_ACCEPTANCE / FINAL_RELEASE_PENDING_USER_APPROVAL。
- 未验证：3h、混合多显示器/DPI、磁盘满/WAL-SHM；BLOCKED：第二用户、G0-1；待审：R7-EXC-001。
