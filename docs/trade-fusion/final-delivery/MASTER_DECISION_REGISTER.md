# 决策登记

| 编号 | 事项 | 状态 | 需谁决定 |
|---|---|---|---|
| D-01 | 销售成本结转与退货冲减口径 | NEEDS_POLICY_DECISION | 用户/会计 |
| D-02 | 毛利口径（含退货、运费、税） | NEEDS_POLICY_DECISION | 用户/会计 |
| D-03 | 库存周转平均库存与期间 | NEEDS_POLICY_DECISION | 用户/会计 |
| D-04 | 应收账龄起算与节假日 | NEEDS_POLICY_DECISION | 用户/会计 |
| D-05 | Gate0 补偿控制是否接受 | PENDING | 用户 |
| D-06 | 符号链接管理员执行窗口 | DONE | 用户 |
| D-07 | 生产迁移与发行批准 | PARTIAL（ZIP 优先；MSI 暂缓；发行未批） | 用户 |
| D-08 | 销售成本跨期归属/退货恢复时点 | USER_SELECTED / ISOLATED_IMPLEMENTATION_VERIFIED（A；正式会计待验） | 用户 |
| D-09 | 毛利是否扣运费/折扣/税 | USER_SELECTED / ISOLATED_IMPLEMENTATION_VERIFIED（A；正式会计待验） | 用户 |
| D-10 | 库存周转平均库存法与期间 | USER_SELECTED / ISOLATED_IMPLEMENTATION_VERIFIED（A；正式会计待验） | 用户 |
| D-11 | 应收账龄起算/截止/节假日/坏账 | USER_SELECTED / ISOLATED_IMPLEMENTATION_VERIFIED（B：开票账龄+到期逾期双口径；正式会计待验） | 用户 |
| D-12 | G0-1 安全验收体系迁移到独立方案 | APPROVED / HOOK_INSTALLED（V7.2） | 用户 |

已定：MOVING_AVERAGE 正式 + FIFO 保留；不引入 weighted_fifo；不接网络/云。

D-08～D-11 的候选选项、推荐值与数字示例见 `R12_POLICY_DECISION_PACK.md`；
D-05～D-11 的原始定义、选项、影响、失败风险与审批格式见 `D05_D11_DECISION_SHEET.md`；
D-08～D-11 的推荐政策、公式、两个数字案例、跨期/退货、报表影响、历史重算与未批准默认行为
见 `D08_D11_CONFIRMATION.md`。
2026-11-13 用户选择 **D-08=A、D-09=A、D-10=A、D-11=B（双口径）**；
隔离实现与 24 项回归见 `D08_D11_APPROVED_ISOLATED_IMPLEMENTATION.md`。
状态 `APPROVED_ISOLATED`，正式会计适用性、法定报表与生产默认仍待审批；
不得据此重算历史、改 Schema V17 或写真实账本。
旧 MDB 范围变更待用户确认，见 `TARGET_SCOPE_AND_RELEASE_DECISIONS.md`。

D-12 审批 1 APPROVED（新体系候选基础）、2 APPROVED（并行门禁）、3 APPROVED_AND_INSTALLED（正式 Hook 已替换）、4 APPROVED_WITH_CONDITIONS（依赖 CVE）、5 ISOLATED_DEVELOPMENT_ONLY（残余风险）。
新标准见 `GATE0_SECURITY_ACCEPTANCE_STANDARD_V2.md`；临时 Hook 验证见 `HOOK_REPLACEMENT_APPROVAL_REQUEST.md`；真实 Hook 已替换：新 `3d0098ac...`；旧 `373de4fe...` 双备份，可回滚。

D-13（2026-11-14）：真实小管家 MDB 历史迁移 `OUT_OF_CURRENT_RELEASE_SCOPE / USER_APPROVED`；
迁移能力/测试/证据保留；空白账套与期初建账转入当前发行必选功能，期初受权写入已 `ISOLATED_VERIFIED`。

D-14（2026-11-15，V3.4.1）：Gate 0 最终决策包 **PENDING_USER_DECISION**，共 8 项（Q1–Q8）：
- Q1 标准 §4 条件 2/3/4 定性（a 全硬前置 / b 部分硬前置+书面残余 / c 全降级）
- Q2 B1 授权范围（a 含 B 阶段隔离适配 / b 仅准入）
- Q3 CVE 无远程 CI 的接受窗口（a 接受至 CI 建立 / b 阻断）
- Q4 G0V2-14 残余 + R7-EXC-001（a 书面接受+批准例外 / b 拒绝并重构）
- Q5 G0V2-15 多用户/DPI 环境（a 指派测试机 / b 书面残余接受后发行、后补测）
- Q6 Oracle JDK 运行时再分发（a 授权 Temurin 下载重建 / b 个人使用接受 Oracle 条款 / c 不内嵌运行时）
- Q7 素材来源确认（a 确认为项目自产 / b 提供第三方可再分发许可）
- Q8 Mimosa/G0-1 历史处置（a 正式记录"新体系取代、G0-1 保留 BLOCKED" / b 等待供应商修复）
批准方式：逐项「选择 + 日期」；主控登记 D-14。本登记不代表已批准任何事项。

D-15（2026-11-16，V4.0）：最终决策包 **PENDING_USER_DECISION**（Q1–Q10，见 `V4_FINAL_USER_DECISIONS.md`）。
其中 Q6（Oracle runtime 再分发）已在 V4 指令授权下通过切换 Eclipse Adoptium Temurin 21.0.13+9 解决并验收；
Q7（素材来源）、Q9（决策数据集保守参数政策）、Q10（正式发行/正式数据）仍待用户。
D-14 所记 V3.4.1 Q6 随之关闭；D-14 其余 Q 并入 D-15。

D-16（2026-11-17，V5.0）：最终发行审批拆分为 A–E 五项，**全部 WAITING_USER_APPROVAL**：
- A 工程候选验收确认；
- B 有限家庭使用发行批准（新隔离账套试点）；
- C 正式载荷接线批准（25 数据集/智能库存/统一壳）；
- D 真实家庭账本接入批准（`FORMAL_USER_DATA_ACCESS` 独立开关）；
- E 残余风险接受与未来维护计划。
批准材料：`V50_FINAL_RELEASE_APPROVAL_REQUEST.md`；风险：`V50_FINAL_RELEASE_RISK_REGISTER.md`。
本登记不代表任何一项已批准；A 的确认不推定 B/C/D/E。Q7（素材）与 Q9（参数政策）仍待用户。

D-17（2026-11-17，V5.1）：最终决策材料重构为 `V51_FINAL_USER_DECISION_MATRIX.md`，
A–E 与 Q7/Q9 逐项列出含义/批准后允许/不批准后果/撤销/是否触达真实账本/推荐与风险；
各项独立不捆绑。Q7 提供“确认自产/提供许可/自产替换/去素材化”四选项；
Q9 建议继续临时参数（`NON_PRODUCTION_PROVISIONAL_PARAMETERS`），满足门槛后再评审。
状态仍为 **WAITING_USER_APPROVAL**，无任何一项被工程自行批准。

D-18（2026-11-17，V6.0）：用户已批准 **C=YES**（现代载荷接线）、**Q7=YES**
（13 PNG 为 ChatGPT 生成）、**Q9=PROVISIONAL**、**打印机=YES**、**第二用户=NO**、
**安全残余=REVIEW**、**D=NOT APPROVED**、**正式财务写入=PROHIBITED**。
工程据此完成现代工作台/25 数据集/智能库存正式集成、真实打印、素材确认与恢复安全修复；
未把 C 解释为 D，未访问真实账本。B（有限家庭使用）与 E（残余风险接受）仍待用户。

D-19（2026-11-17，V6.1）：十项独立审计完成，候选 `b505f475…` 标记
`RELEASE_CANDIDATE_VERIFIED / READY_FOR_MANUAL_ACCEPTANCE`；
最终发行仍为 `PENDING_USER_APPROVAL`。3h 稳定性、混合 DPI、磁盘满/WAL-SHM 保持 NOT_VERIFIED；
真实第二用户/G0-1 BLOCKED；R7-EXC-001 待审。未新增任何授权。

D-20（2026-11-18，V6.1 可用性补丁）：按用户“字小、弹窗小”反馈，在既定授权内调整字号档位
（150/175/200%）、主要弹窗尺寸、登录窗口小屏适配，并修复库存权限保存前自动 PIN 验证。
候选 `465a1d77…` 重新通过双构建一致、243/0 来源、双部署/Unicode/页面冒烟、许可 37/37
与正式全量 1350/0/0/23。未改变 Schema、财务政策、真实账本访问状态或最终发行状态；
`FINAL_RELEASE` 仍 `PENDING_USER_APPROVAL`。
