# 风险登记

更新：2026-11-13。

| 编号 | 风险 | 等级 | 状态 | 缓解/证据 |
|---|---|---|---|---|
| RK-01 | R10/R11 库存算法双实现 | 高 | CLOSED | R12-02 共享模块，原型与集成均委托，隔离审计通过 |
| RK-02 | 17 数据集仅定义 | 高 | CLOSED | R12-01 25 数据集全部执行，设计器与方案测试通过 |
| RK-03 | 财务政策未定 | 高 | APPROVED_ISOLATED | 用户选择 D-08=A/D-09=A/D-10=A/D-11=B；隔离实现 24 项通过；正式会计适用性待验 |
| RK-04 | G0-1 引擎覆盖不足 | 高 | BLOCKED | `G0-1_PIPELINE_LOSS_ANALYSIS.md`：封印投影不消费 Java callGraph facts；同一引擎 IR enforce 能检测 sink；Git 门禁 346 MiB/100k 边结构性 `scanner_enobufs`；Semgrep/MCP/PyCG 入口仍不完整 |
| RK-12 | 封印扫描未运行 IR enforce | 高 | BLOCKED | `G0-1_TWO_ISSUES_SEPARATION.md`：A 输出体积 OPEN、B 封印覆盖 BLOCKED；供应商报告已备未提交；隔离控制 `ISOLATED_ENGINEERING_CONTROLS_VERIFIED` 不等于 G0_PASS |
| RK-13 | 便携替换非真实版本升级 | 中 | PARTIAL | A2 同版本替换/坏配置恢复通过；MSI 2.1.0→2.1.1 升级/回滚仍 NOT_VERIFIED |
| RK-05 | G0-2 符号链接未验 | 中 | CLOSED | 管理员真实执行 2/0/0/0；`Accept-G02Evidence.ps1` → `G02_PASS`；证据 `evidence/gate0/g02-pass-20261113-1907/` |
| RK-06 | 正式数据未接入 | 高 | 设计内 | Gate 0 关闭前禁止；正式源未配置时失败关闭 |
| RK-07 | 旧系统迁移兼容未验 | 高 | PARTIAL | 只读 SPI、合成夹具、Jackcess 生成 Jet 样本解码；真实小管家样本仍 BLOCKED |
| RK-08 | 安装/升级未验证 | 中 | PARTIAL | app-image 构建/持久化/安装卸载重装通过；MSI/升级回滚 BLOCKED（无 WiX） |
| RK-09 | MDB 依赖供应链未扫描 | 中 | OPEN | Jackcess/commons 仅集成模块；未运行 CVE 扫描，发布前必须补 |
| RK-10 | 统一入口未接正式 Service | 高 | BLOCKED | 需 Gate 0/用户批准；合成 Shell 不得冒充正式产品 |
| RK-11 | 多 Windows 用户/真实 DPI 未验 | 中 | BLOCKED | 需第二用户与真实显示环境 |
| RK-14 | 新安全方案残余：依赖 CVE/静态规则/无 sealed ledger | 高 | OPEN | GATE0_SECURITY_ACCEPTANCE_REFACTOR_PROPOSAL.md；32 包中 30 未知；需联网 OWASP/OSV 与规则补强 |
| RK-15 | Git Hook 替换未批准 | 高 | CONDITIONALLY_DEFERRED | 临时仓库安装/正反例/回滚/全新 checkout/中文空格通过；真实 hook 哈希未变；需再次批准替换 |
| RK-16 | Gate 0 V2 正式准入未完成 | 高 | OPEN | G0V2-13/14/15/17/19 未完成；正式数据/发行前必须补齐；当前仅隔离开发 |
