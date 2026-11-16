# 依赖图

```text
R11 契约/UI Kit/适配器
  ├─ R12-01 25 数据集可执行（DONE） ──> R14 正式报表（需 Gate0 + 授权 SQL）
  ├─ R12-02 共享算法模块（DONE） ────> R15 正式智能库存（需历史数据管道）
  ├─ R12-03 财务口径（FORMULA_TESTED，D-08..D-11 待批） ──> R16 财务报表
  ├─ R12-04 授权读适配器（DONE，合成） ──> R13/R14/R15（需 Gate0 补偿批准）
  ├─ R12-06 迁移（能力保留；真实迁移 `OUT_OF_CURRENT_RELEASE_SCOPE / USER_APPROVED`） ──> R17 仅在用户重新授权后启动
  └─ R12-07 安装（app-image 生命周期 DONE；MSI/升级 BLOCKED） ──> R18 发布
Gate0：G0-2（已 PASS）→ G0-1（补偿控制审批）→ 生产数据接入许可
正式集成：G0-1 + D-05/D-07 批准 → 正式 Service/Repository 接线 → 统一入口验收
```

2026-11-14：真实 MDB 历史迁移已由用户批准移出当前发行范围；解码/映射/预演能力与证据保留，未删除。

V3.4.1（2026-11-15）：运行时依赖图未变化（`mvn -o dependency:list` 32 项，JavaFX 8 + 24）；
新增仅为开发期工具（`LicenseAudit.mjs`、`CveExceptionGate.mjs`、`Test-G0V2-14Taint.mjs`、
`Test-CveExceptionGate.mjs`）与夹具，不进入发行 JAR/ZIP；候选 ZIP `app/lib` 与依赖图 32/32 一致。

V4.0（2026-11-16）：运行时依赖图未变（32 项）；新增 dev-only 模块 `billing-formal-isolated`
依赖已安装根构件 `com.billing:billing:2.1.0` + `billing-integration`，不进入发行 ZIP；
运行时由 Oracle JDK 21.0.11 切换为 Eclipse Adoptium Temurin 21.0.13+9。
