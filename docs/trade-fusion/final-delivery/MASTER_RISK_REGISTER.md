# 风险登记

更新：2026-11-15（V3.4.1）。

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
| RK-14 | 新安全方案残余：依赖 CVE/静态规则/封印 | 中 | PARTIAL | V3.4.1：14 双层检测+全库证据；17 链式 1712 项；13 例外门禁；剩余：OWASP/远程 CI（Q3）与 14 残余书面接受（Q4） |
| RK-15 | Git Hook 替换未批准 | 高 | CLOSED | V7.2 已批准并安装：新 `3d0098ac...`；旧 `373de4fe...` 双备份；首次提交 BSG_OK；临时/安装后正反例与回滚通过 |
| RK-16 | Gate 0 V2 正式准入未完成 | 高 | OPEN | 13/14/17/19 技术面完成；18 PARTIAL（Q6/Q7）；15 EXECUTION_BLOCKED；正式数据接入未批；当前仅隔离开发 |

| RK-17 | 内嵌运行时再分发条款 | 高 | CLOSED | V4：已切换 Eclipse Adoptium Temurin 21.0.13+9（GPLv2+CE），官方 API + SHA-256；ZIP 重建验收 |
| RK-18 | 13 个 PNG 素材来源未确认 | 中 | WAITING_USER_APPROVAL | `ASSET_PROVENANCE.md`（STATUS: UNCONFIRMED_PENDING_OWNER）逐文件 SHA-256；无字体捆绑、无第三方署名线索；Q7 |
| RK-19 | R7-EXC-001（迁移脚本执行器）例外待批 | 中 | WAITING_USER_APPROVAL | 哈希绑定+审批门控；未批准前 Migrator 变更被阻断；补偿控制：脚本 SHA-256 常量校验/关键字白名单/事务+FK/清单测试（Q4） |
| RK-20 | CVE 计划触发/周节奏 | 中 | PARTIAL | 计划触发已实测 2026-11-16 19:49 result=0；周节奏待 2026-11-23 09:00 |
| RK-21 | Mimosa ledger 3 open 无法安全升级 | 中 | BLOCKED | 逐项工程定性完成；厂商 validate 拒绝（非最新完整批次）；G0-1 仍 BLOCKED |

| RK-22 | 6 个决策数据集使用固定保守参数 | 中 | WAITING_USER_APPROVAL | 提前期 7 天/σ2/MOQ1/包装1/服务水平0.95；输出标注样本不足；禁止生产决策（Q9） |
| RK-23 | 现代 UI/25 数据集未进入正式产品载荷 | 中 | BLOCKED | dev-only；受 Gate 0/B1 边界；正式产品入口未改（Q2/Q10） |

V5.0 更新（2026-11-17）：详见 `V50_FINAL_RELEASE_RISK_REGISTER.md`（R50-01..15）。
- 新增已修复：D49-01 适配器无会话读取（P1）、D49-02 退出竞态（P2）。
- 候选状态：`RELEASE_CANDIDATE_PARTIAL`；ZIP `21386f6b…` 两次构建一致；`RC_PROVENANCE_VERIFIED`。
- 阻断发行：G0-1（R50-01）、R7-EXC-001（R50-02）、素材 Q7（R50-06）、Q9（R50-07）、
  正式载荷 C（R50-08）、真实账本 D（R50-09）、真实双用户（R50-04）。
- 未验证：多 DPI、实机打印、长时运行、恢复中强杀/磁盘满、正式 `TradeGuiE2ETest` 全套。

V5.1 独立审计更新（2026-11-17）：
- `TradeGuiE2ETest` 已真实执行 21/0/0/0；多用户/混合 DPI/打印/长时仍受限。
- 新增 **F-V51-01**（P2）：恢复“改名→复制”窗口强杀后下次启动会建空账本；
  原库保留为 `.replaced_`，人工改回可完整恢复（隔离测试复现）；包内手册已写明，
  启动守卫修复需 C 审批。详见 `V51_BACKUP_RECOVERY_RISK_REVIEW.md`。
- 最终 ZIP 不含现代工作台/25 数据集/决策中心（真实性报告已澄清）；素材 Q7 仍为发行硬门槛。

V6.0 更新（2026-11-17）：
- **F-V51-01 已修复**：恢复改为 staging 先校验后切换；启动守卫在主库缺失且有 `.replaced_`/staging 时
  失败关闭，不再创建空账本；守卫测试 8/0；见 `V6_FINAL_GAP_TABLE.md` A1–A3。
- Q7 已关闭：13 PNG 用户确认 ChatGPT 生成；LicenseAudit 素材 OK；哈希冻结。
- 现代工作台/25 数据集/智能库存已进入正式载荷并通过 ZIP 页面冒烟；C 已落地。
- 新剩余：真实第二用户 BLOCKED、G0-1 BLOCKED、R7-EXC-001 待审、混合 DPI/1h-3h/磁盘满 NOT_VERIFIED。
- 最终候选 ZIP `468add90…`、JAR `d247724e…`；状态 `RELEASE_CANDIDATE_PARTIAL`。

V6.1 更新（2026-11-17）：
- 修复 F-V61-01（撤权旧成本残留）、F-V61-05（迟到计算回填）、数据集分组初始化；
- 候选 ZIP `b505f475…`、JAR `1db8b956…`、source `57da5be`；243/0 provenance；
- 1h 稳定性 PASS；3h/混合 DPI/磁盘满 NOT_VERIFIED；
- 状态提升为 `RELEASE_CANDIDATE_VERIFIED + READY_FOR_MANUAL_ACCEPTANCE`；
  D/B/E、R7-EXC-001、G0-1、第二用户仍待用户/外部。

V6.1 可用性补丁（2026-11-18）：
- 新增字号 150/175/200%、主要弹窗放大、登录窗口小屏高 DPI 自适应；
- 库存权限保存前自动 PIN 验证；监听器异常隔离，避免误报保存失败；
- 新候选 ZIP `465a1d77…`、JAR `b4d3a7a9…`、source `5e9ce93`；正式全量 1350/0/0/23；
- 残余风险不变：3h/混合 DPI/磁盘满 NOT_VERIFIED；Mimosa INCONCLUSIVE（4 条既有 tools advisory），
  G0-1 仍 BLOCKED；不得宣称项目安全或最终发行批准。
