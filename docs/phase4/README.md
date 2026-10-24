# Billing V2.0 第四阶段 A 设计交付索引

本目录仅包含阶段四 A 的规划与技术设计，没有智能模块代码或数据库迁移。

> 2026-10-17 产品范围已调整为 PC 本地离线单机版。阶段四仍只实现本地智能财务分析；
> 设计文档中如有局域网、多设备或远程访问的前瞻性描述，均不再构成实施要求。
> 当前有效路线见 [V2 五阶段开发路线](../V2_FIVE_PHASE_ROADMAP.md)。

1. [智能分析 PRD V1.0](BILLING_V2_PHASE4_INTELLIGENCE_PRD_V1.md)
2. [八大智能算法与计算口径设计](BILLING_V2_PHASE4_ALGORITHM_SPEC.md)
3. [本地智能分析架构及数据流方案](BILLING_V2_PHASE4_ARCHITECTURE_DATA_FLOW.md)
4. [智能财务中心 JavaFX UI/UX 设计方案](BILLING_V2_PHASE4_UI_UX_DESIGN.md)
5. [权限隔离、缓存与数据库迁移方案](BILLING_V2_PHASE4_PRIVACY_CACHE_MIGRATION.md)
6. [阶段四 A-F 开发任务与验收标准](BILLING_V2_PHASE4_DELIVERY_PLAN.md)

门禁结论（2026-10-23）：阶段三 A–F 已正式验收并以 `billing-phase3-complete` 封存；本目录六份阶段四 A 设计文档及本索引均完整。阶段四 B 已具备进入正式技术审查与开发授权的前置条件，但尚未获得本轮之外的开发授权，因此不得开始 B–F 编码，也未创建 `phase4-local-intelligence` 分支。

## 阶段四 B 授权与交付记录

上述门禁保留为阶段四 A 文档交付时的历史记录。用户随后正式批准第四阶段 B；开发分支为 `phase4-local-intelligence`，起点为 `billing-phase3-complete` 对应的 `f1e7703c30503af443d89c515ad92c2c3db5a1fe`，开工完整回归为 610 项通过。

B1 异常消费、B2 疑似重复扣款和 B3 固定周期支出的实际规则、测试结果、限制与安全检查点见 [阶段四 B 验收报告](BILLING_V2_PHASE4_B_ACCEPTANCE.md)。本轮不包含阶段四 C–F；持久反馈与 Schema V3 仍需单独批准。
