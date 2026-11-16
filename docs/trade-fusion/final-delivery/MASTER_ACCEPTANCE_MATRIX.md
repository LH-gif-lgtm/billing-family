# 验收矩阵

更新：2026-11-13。图例：PASS（本轮证据）/ PARTIAL（部分证据）/ BLOCKED（外部门禁）/ NOT_MET。

| 能力 | 原型 | 集成契约/合成 | 正式 UI/数据 | 判定 |
|---|---|---|---|---|
| 采购/销售/库存/资金 | PASS | PASS（五链路 E2E、凭证授权） | BLOCKED（Gate 0） | 合成 PASS；正式未接 |
| 25 报表数据集 | PASS（25） | PASS（25 可执行、设计器、方案） | BLOCKED（正式源未配置） | 报表引擎 PASS；正式源 BLOCKED |
| 智能库存 | PASS（R10 委托共享算法） | PASS（共享模块、12 规则、调拨/资金） | BLOCKED（正式销售/库存输入） | 算法 PASS；正式输入 BLOCKED |
| 财务口径 | — | PASS（6 金标准 + 4 政策示例 + 25 项政策 + 3 项 D-11 服务 + 正式 D-11=B 账龄 3 项 + 正式 D-08/09/10 毛利 4 项，均含跨模块金向量对账） | PARTIAL（USER_SELECTED / ISOLATED_IMPLEMENTATION_VERIFIED；正式会计/正式数据待验） | 公式与隔离实现 PASS；正式会计 BLOCKED |
| 授权读模型 | — | PASS（五端口、撤权、COST/EXPORT、关联遮蔽） | BLOCKED（正式 Service） | 契约 PASS；正式未接 |
| 迁移 | — | PASS（合成引擎/预演/SPI/夹具/真实 Jet 只读解码） | `OUT_OF_CURRENT_RELEASE_SCOPE / USER_APPROVED` | 能力保留；真实迁移不作当前发行验收 |
| 空白账套/期初建账 | — | `ISOLATED_VERIFIED`（期初建账→四类总账凭证→冲销/下游保护→重新建账→JavaFX 真实窗口 E2E；服务 9 + GUI 1；`OPENING_BALANCE_ACCEPTANCE_V1.md`） | INTEGRATION_BLOCKED（正式数据准入待 Gate 0 V2；UI 已具备） | 合成 + 真实窗口通过；正式数据未接 |
| 期初后报表 | — | `ISOLATED_VERIFIED`（D-11=B 双口径账龄服务+会计页卡+字节可比 CSV；D-08/09/10 毛利/周转服务+会计页卡；共享金向量对账 3+4 项；双回归 1314/0/0/22 + 149/0/0） | INTEGRATION_BLOCKED（正式数据准入待 Gate 0 V2；UI 已具备） | 合成通过；正式数据未接 |
| 安装/发行 | — | PASS（app-image 生命周期；per-machine MSI 构建 + 载荷/GUI 验证） | BLOCKED（MSI 安装/升级/卸载、签名、多用户、批准） | app-image & 构建 PASS；安装生命周期 BLOCKED |
| 备份恢复 | — | PARTIAL（R15-01 65 项；G0-2 两项符号链接已管理员 PASS） | BLOCKED（其余 G0-1/政策） | 隔离 PASS；G0-2 PASS |
| Gate 0 | — | G0-1 丢失点已定位（封印投影不消费 Java callGraph facts；IR enforce 可检测） | BLOCKED（G0-1 V2 正式准入未完成、Hook 替换待批、政策；G0-2 已 PASS） | 不得放行正式数据 |

总体：**INCOMPLETE**。合成/契约层证据充分；正式数据与发行批准受外部门禁。

V3.4.1 更新（2026-11-15，HEAD `af6d3cd`）：Gate 0 V2 工程面显著推进但未批准——
G0V2-13/14/17/19 技术面 VERIFIED（本地持续机制、双层污点、1712 项链式封印、非 Java 门禁），
G0V2-18 PARTIAL（依赖 32/32 许可 OK；运行时/素材待用户 Q6/Q7），G0V2-15 EXECUTION_BLOCKED，
G0V2-20 3 条历史 open 已逐项定性但 ledger 不可安全升级；B1=PENDING_USER_DECISION，
FORMAL_ACCESS=DISABLED，GATE0=NOT_APPROVED。总体仍 **INCOMPLETE**。

V4.0 更新（2026-11-16）：报表正确性 DONE（29 测试）；25 数据集隔离适配 DONE（19 正式 + 6 保守参数）；
现代 dev 数据集 GUI 与统一隔离入口 DONE（真实 Stage 25 集/跨模块刷新）；Temurin 运行时切换与 ZIP
重建 DONE（201 项、双部署 PASS）。正式产品 UI/正式数据仍未授权；总体仍 **INCOMPLETE**。
