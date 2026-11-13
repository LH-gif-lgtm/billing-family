# G0-1 辅助扫描说明（2026-11-13）

只读工具运行，不修改代码或账本。

| 检查 | 结果 | 解读 |
|---|---|---|
| `mimosa git-secrets .` | 332 个提交；未发现历史硬编码凭据 | 只覆盖其规则范围，不等于全仓库无秘密 |
| `mimosa pii-check .` | 740 源码文件；2 条 high | 两条均为误报：`InventoryIntelligence.java:78` 是 Acklam 正态分位系数（浮点常量串被 Luhn 命中）；`TradeVoucherLifecycleMigrationTest.java:35` 是 UUID 测试夹具（`0000-...-0111`）。未发现真实卡号；不自行清 finding |
| `mimosa license-check .` | 0 个 package.json | 该检查面向 Node 依赖，**不覆盖** Maven/Jackcess；不能据此宣称许可证合规 |
| `mimosa supply-chain-check .` | 0 个依赖/锁文件 | 不覆盖 Maven；不能据此宣称供应链治理通过 |

证据：`evidence/gate0/20261113-aux/`。

结论：辅助检查提供了部分正面/负面证据，但既不能关闭 G0-1，也不能替代 Maven 依赖 CVE 扫描
（RK-09 仍 OPEN）。不得据此宣称项目安全。
