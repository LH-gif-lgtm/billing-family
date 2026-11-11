# 恢复指南

## 新会话第一步

```bash
git rev-parse HEAD
git status --short
cd C:/Users/L.L/Desktop/billing
mvn -o -B -f p5-modern/pom.xml verify
```

确认 HEAD 与工作区（应仅 3 个 R6/R7 遗留修改）。

## 下一任务选择

优先 R12-02b：让 R10 原型依赖 `billing-inventory-intelligence`（先 `mvn -f p5-modern/pom.xml install -DskipTests`），将 DecisionMath/DecisionForecast 委托共享模块并跑原型 46 项回归；随后 R12-01。原始步骤：
1. 新建 `p5-modern/billing-inventory-intelligence`（纯 JDK，无 JavaFX/DB）。
2. 从 `p5-prototype` 的 DecisionMath/DecisionForecast/DecisionEngine 提取纯函数与结果模型（保留原型行为）。
3. 让原型与 R11 适配器共同依赖该模块；R11 删除 `ContractDecision` 简化口径。
4. 金标准 + 跨模块同输入同输出测试；旧结果对比。
若选择 R12-01：先实现 17 个 DEFINITION_ONLY 数据集的 loader，复用 ReportEngine 语义（过滤/分组/分页），逐项 14 点验收。

## 注意

- 不接正式数据；不改 Schema V17；不开 DS/提权；不 push。
- 每批次：测试→证据→门禁→本地提交→更新本目录任务表。
