# 依赖图

```text
R11 契约/UI Kit/适配器
  ├─ R12-01 25 数据集可执行（DONE） ──> R14 正式报表（需 Gate0 + 授权 SQL）
  ├─ R12-02 共享算法模块（DONE） ────> R15 正式智能库存（需历史数据管道）
  ├─ R12-03 财务口径（FORMULA_TESTED，D-08..D-11 待批） ──> R16 财务报表
  ├─ R12-04 授权读适配器（DONE，合成） ──> R13/R14/R15（需 Gate0 补偿批准）
  ├─ R12-06 迁移（合成/GUI/生成 Jet 样本 DONE；真实小管家样本 BLOCKED） ──> R17 正式迁移
  └─ R12-07 安装（app-image 生命周期 DONE；MSI/升级 BLOCKED） ──> R18 发布
Gate0：G0-2（用户管理员）→ G0-1（补偿控制审批）→ 生产数据接入许可
正式集成：G0-1/G0-2 + D-05/D-07 批准 → 正式 Service/Repository 接线 → 统一入口验收
```
