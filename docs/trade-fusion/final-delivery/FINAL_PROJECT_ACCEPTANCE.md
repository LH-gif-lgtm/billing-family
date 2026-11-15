# 最终验收（当前）

总体状态：**INCOMPLETE**。
最近检查点：**2026-11-14 V2.0**——正式 1316 / 0 fail / 0 error / 22 skip（BUILD SUCCESS）；集成 150 / 0 / 0；期初 GUI E2E 1/0/0（含统一报表入口断言）；统一报表入口 `ISOLATED_VERIFIED`；ZIP 候选重建自最新 HEAD（`RC_PROVENANCE_VERIFIED`，sourceCommit=1b11876…，打包 jar 功能探针 10/10，`PORTABLE_DEPLOYMENT_VERIFIED`，中文/空格路径 PASS）。

| # | 验收条件 | 当前状态 | 证据与阻断 |
|---|---|---|---|
| 1 | 普通 Windows 用户无需开发环境安装、登录、离线使用 | PARTIAL | 便携 ZIP 双部署（最新 HEAD 候选）：首次登录、145 账单、重启、备份恢复、B 部署 0 账单隔离；扩展：A2 同版本替换、导出 144 行/BOM、中文/空格路径、坏 data.dir exit 5 无回退；MSI 生命周期未验 |
| 2 | 正式入口提供融合后的家庭与商贸产品 | NOT_MET | 正式 Launcher 已有家庭应用；现代 Shell 与正式 Service 接线受 Gate 0 阻断 |
| 3 | 家庭记账/账户/预算/储蓄/共享隐私 | PARTIAL | 正式应用既有实现与 1297 回归；家庭 GUI 未在融合入口重新验收 |
| 4 | 采购/销售/退货/调拨/盘点/收付款/核销/冲正持久化 | PARTIAL | 正式 GUI E2E 18 项通过（采购/销售/退货/质量/退款/核销）；融合 UI 未验收 |
| 5 | 库存/资金/成本/应收应付/凭证/报表一致、无部分记账 | PARTIAL | GUI E2E 覆盖库存/成本/应付/销售退货/对账/期初闭环/数据安全备份恢复；统一报表中心新增商贸 4 Tab（总览/毛利周转/账龄/凭证+溯源钻取，正式数据+COST 门禁+跨期 fail-closed）；25 数据集正式适配仍受 Gate 0 阻断 |
| 6 | 正式授权与 Windows 多用户隔离 | PARTIAL | 合成安全矩阵、五端口失败关闭；G0-2 符号链接管理员 2/0/0/0 已 PASS；多 Windows 用户 NOT_VERIFIED |
| 7 | 报表/智能库存接正式业务数据并符合政策 | NOT_MET | `ReportGateway` 正式源未配置（失败关闭维持）；D-08～D-11 已批并正式实现（账龄×2/毛利/周转，金向量对账，COST 门禁 fail-closed），正式会计适用性待验 |
| 8 | 备份恢复/损坏拒绝/中断保护/路径安全/回滚 | PARTIAL | R15-01 65 项；G0-2 两项符号链接已管理员 PASS；候选 CLI 损坏拒绝/有效恢复；便携损坏实时库 exit 2 文件保留、恢复 145；**UI 备份/恢复真实窗口 E2E + 存储故障注入（真实 ACL 拒绝/SQLITE_FULL）3/0/0/0 已完成**（V3.1-D1） |
| 9 | 真实样本迁移、预演、持久化、幂等、回滚、对账 | `OUT_OF_CURRENT_RELEASE_SCOPE / USER_APPROVED` | 合成迁移 + 预演 + 生成 Jet 只读解码能力保留；真实迁移移出当前发行范围；空白账套/期初建账转入必选功能；期初写入 `ISOLATED_VERIFIED`（合成 SQLite；含期初后采购/销售/收款闭环），正式 UI/数据准入待批 |
| 10 | 安装/重启/升级失败回滚/卸载保留/重装 | PARTIAL | app-image 生命周期通过；便携同版本替换（升级形状）通过；MSI 真实 2.1.0→2.1.1 升级/回滚 NOT_VERIFIED |
| 11 | 全量回归、GUI、Windows、安全、性能验收 | PARTIAL | 正式 1297（GUI 启用，仅 2 个符号链接 skip）、现代 168、GUI 19/19；隔离控制 22+42/0 skip 通过；新安全方案 `SECURITY_ACCEPTANCE_VERIFIED`（22+119；OSV 28/0/0；Hook 已替换；新体系正式准入待批）；真实 Windows 安装/DPI/封印安全门禁未全验 |
| 12 | 财务政策、补偿控制、真实数据与发行批准 | NOT_MET | D-08～D-11 已选并隔离实现（APPROVED_ISOLATED，正式会计待验）；G0-1、发行未批准；G0-2 已 PASS；新安全方案方向已批；Hook 已替换；正式准入待批 |
| 13 | 用户说明、恢复手册、迁移/发行说明、源码、依赖、构建、校验 | PARTIAL（候选文档齐全） | CANDIDATE_USER_GUIDE、CANDIDATE_RELEASE_NOTES、R12_MDB_READER_REPORT、依赖评审、构建/校验脚本、候选哈希；最终产品手册待正式发行 |
| 14 | 候选与已验收源码对应、可按记录重建 | MET（候选范围） | `RC_PROVENANCE_VERIFIED`：旧候选 `7ba77b8`/`1b11876…` 保留为历史；最新候选（2026-11-15）sourceCommit `1291d45…`，219 哈希 0 失败 + 打包 jar 业务探针 17/17 + **JAR/app-image/ZIP 字节级可重现构建 PASS**（V3.1-D4）；重建脚本已实测 |

## 结论

- 不存在“全部剩余必要工作仅被外部阻塞”的条件：仍有真实 MDB、MSI 真实升级、G0-1、政策批准和正式 Service 集成等门禁。
- 也不满足 FINAL_PASS；不得标记 ENGINEERING_COMPLETE / RELEASE_BLOCKED 来掩盖未完成的真实验收。
- G0-2 已 PASS；可自主推进的剩余项已在本轮检查，其余依赖外部条件。
