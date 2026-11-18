# 进度日志

| 日期 | 检查点 | 事件 | 测试 | 提交 |
|---|---|---|---|---|
| 2026-11-11 | 3f259e1 | R10 收口（22 文档，46/46） | 正式 1297；原型 46 | e55be74/3f259e1 |
| 2026-11-11 | 080615d | R11 UI Kit + 契约 + 四适配器 + Showcase | R11 26/26；正式 1297 | 080615d |
| 2026-11-11 | 5aa6160 | R11 文档收口 | 资产 6/6、112/112、31/31 | 16d1042/5aa6160 |
| 2026-11-13 | 本轮 | R12-09：候选发行说明、风险登记/依赖图校正；正式 1297 + 现代 161 已复跑 | 全量 BUILD SUCCESS | HEAD 提交后 |
| 2026-11-13 | 本轮 | G0-1 最小 Java 复现：scan 3 边含跨文件，sealed pathAnalysis=0；G0-2 接收器/MSI 预检/D08-D11 表 | 证据归档 | HEAD 提交后 |
| 2026-11-13 | 本轮 | G0-1 链路丢失点：封印投影只读 TS/JS/Python projectModel；Java callGraph facts 未消费；IR enforce 可检测 sink | 9 文件 21/23 边；sealed 0；enforce 2 high vs 对照 0；Repro exit 0 | 62bc45b |
| 2026-11-13 | 本轮 | G0-1 Git 门禁 ENOBUFS：全仓 346 MiB / 100k 边；10k 边 33.9 MiB 仍 partial | `scanner_enobufs` 结构性定位 | HEAD 提交后 |
| 2026-11-13 | 本轮 | 供应商报告 + 两问题分离 + 隔离工程控制 + 便携替换/配置恢复 | 控制 22+42/0 skip；G0-2 24/2 skip；便携 145 | HEAD 提交后 |
| 2026-11-13 | 本轮 | **G0-2 管理员 PASS**：原始 Surefire + Maven 日志 + 助手摘要复核 | 2/0/0/0；`G02_PASS`；Gate 0 仍 BLOCKED（G0-1） | HEAD 提交后 |
| 2026-11-13 | 本轮 | D-08=A/D-09=A/D-10=A/D-11=B 隔离实现；MDB 范围分析；期初计划；便携导出 | 政策 24 项；期初 7 项；现代 200 全过；导出 144 行/BOM | HEAD 提交后 |
| 2026-11-13 | 本轮 | 独立安全验收方案：本地 Semgrep/规则、SQL gate、依赖清单、动态安全套件；Mimosa 证据保留 | `SECURITY_ACCEPTANCE_VERIFIED`；现代 22 + 正式 119；真实 hook 未变 | HEAD 提交后 |
| 2026-11-13 | 本轮 | 安全体系 V2 标准 + Hook 替换临时验证（安装/注入/弱加密/符号链接/工具故障/备份恢复/全新 checkout 中文空格） | `HOOK_REPLACEMENT_CONTROLS_VERIFIED`；真实 hook 未变；V2 标准待细批 | HEAD 提交后 |
| 2026-11-13 | 本轮 | OSV 公开漏洞查询接入安全套件 | 28 unique / 0 known / 0 unknown；OSV 控件三态通过 | HEAD 提交后 |
| 2026-11-13 | 本轮 | **V7.2 Git Hook 正式替换**；OSV 交叉核对；依赖 32/28 差异说明 | 新 `3d0098ac...`，旧双备份；首次提交 BSG_OK；OSV 28/0/0 | HEAD 提交后 |
| 2026-11-13 | 6694794 | 便携 ZIP 74.7MB；187 entries；解压 GUI PASS | `PORTABLE_ARCHIVE_BUILT` | 6694794 |
| 2026-11-13 | 6db53a1 | CSV 公式前缀中和；集成 107/107 | 集成 107/0/0/0 | 6db53a1 |
| 2026-11-13 | 8cd7c84 | MSI 生命周期助手 dry-run；检测到真实账本，拒绝 -Run | dry-run exit 0 | 8cd7c84 |
| 2026-11-13 | 46b81b9 | R12-06h：重复库存键/凭证号隔离；集成 101/101 | 集成 101/0/0/0 | 46b81b9 |
| 2026-11-13 | 84d7d73 | 用户指南/发行说明同步 MSI per-machine 状态 | 文档核对 | 84d7d73 |
| 2026-11-13 | 3b9cb7a | MSI 固定 UpgradeCode；2.1.1 升级元数据验证；载荷 GUI 通过 | `INSTALLER_PACKAGE_VERIFIED` | 3b9cb7a |
| 2026-11-13 | 30aed27 | Gate0 解阻包：G0-1 证据/补偿、G0-2 助手、WiX/MDB/决策/多用户/集成计划 | R7 exit 0；G0-2 2 skip | 30aed27 |
| 2026-11-13 | e3b3088 | 全量复跑：正式 1297/0/0/21（5:48）；现代 reactor 161/0/0/0；候选来源复核通过 | BUILD SUCCESS | e3b3088 |
| 2026-11-13 | de4bb6a | R12-07g：候选级备份/损坏拒绝/恢复/体检；145 账单不变 | `CANDIDATE_BACKUP_RESTORE_TESTED` | de4bb6a |
| 2026-11-13 | fd76387 | R12-06f：缺失 MDB 表显式 TABLE_NOT_FOUND；集成 100/100 | 集成 100/0/0/0 | fd76387 |
| 2026-11-13 | 5935c15 | R12-04b：目录/映射一致性测试；集成 98/98 | 集成 98/0/0/0 | 5935c15 |
| 2026-11-13 | 90958a3 | R12-06e：迁移幂等指纹按内容 + 回滚保留标记 + 空单元格归一；集成 97/97 | 集成 97/0/0/0 | 90958a3 |
| 2026-11-13 | cf9f5dc | R12-04b：全部 costSensitive 报表在网关边界强制 COST；集成 94/94 | 集成 94/0/0/0 | cf9f5dc |
| 2026-11-13 | eccb1ac | R12-08：候选使用/备份恢复/更新卸载/故障排查说明；明确非正式发行 | 文档核对 | eccb1ac |
| 2026-11-13 | c465c67 | 验收矩阵/最终验收/执行计划校正；现代 reactor 154 全过 | UI Kit 2 / 共享 11 / 集成 93 / 原型 48 | c465c67 |
| 2026-11-13 | 1c5b24d | R12-03b：D-08～D-11 选项包 + 4 项数字示例测试（政策仍待批） | 4/4 通过 | 1c5b24d |
| 2026-11-13 | b2cb5b5 | R12-07f：重建 RC（MANIFEST 含 sourceCommit/inputHash）+ 来源/持久化/运行时/生命周期全过 | provenance/persistence/runtime/lifecycle 均 exit 0 | b2cb5b5 |
| 2026-11-13 | 7ba77b8 | R12-06d：迁移预演可选择合成夹具文件；真实 MDB 仅探测并拒绝；集成 89/89 | 集成 89/0/0/0 | 7ba77b8 |
| 2026-11-13 | 0f0c3bb | R12-07d/e：候选来源核对（219 哈希 0 失败）+ app-image 安装/卸载/重装生命周期；MSI 仍 BLOCKED（无 WiX） | provenance exit 0；lifecycle exit 0 | 0f0c3bb |
| 2026-11-13 | 2979b79 | R12-06b：只读 MDB SPI（探测/只读打开/拒绝符号链接）+ 合成夹具 + 映射；集成 88/88 | 集成 88/0/0/0 | 2979b79 |
| 2026-11-13 | HEAD | R12-07c：RC 合成业务持久化（145 账单重启一致/quick_check 通过） | seed+GUI+restart | 本轮 |
| 2026-11-13 | 700d2a6 | R12-06c：迁移预演 GUI；集成 80/80 | reactor 全绿 | 700d2a6 |
| 2026-11-13 | 24c9751 | 正式全量 1297/0/0/21 通过；AGENTS 规则生效 | 5:35 BUILD SUCCESS | 24c9751 |
| 2026-11-13 | a633493 | R15-01：正式备份恢复 65 项（0 fail/2 skip 符号链接） | BUILD SUCCESS | 176a544 |
| 2026-11-12 | a633493 | R14-04：五端口失败关闭 + 安全矩阵；集成 79/79 | a633493 | a633493 |
| 2026-11-12 | 8b2db30 | R14-02/03：Shell 报表经 Gateway；集成 74/74 | 8b2db30 | 8b2db30 |
| 2026-11-12 | 88946c1 | R12-05b Bounds + R14-01 Gateway；集成 72/72 | 88946c1 | 88946c1 |
| 2026-11-12 | 2f4c44c | R13-03：Shell 五链路 E2E；集成 68/68 | 2f4c44c | 2f4c44c |
| 2026-11-12 | 779fafd | R13-02：IntegrationShell；集成 67/67 | 779fafd | 779fafd |
| 2026-11-12 | f926852 | R13-01：IntegrationBridge；集成 65/65 | f926852 | f926852 |
| 2026-11-12 | 5d606bf | R12-07a2：真实 GUI/重启/账本持久化；安装器 NOT_VERIFIED | APP_IMAGE_DEPLOYMENT_TESTED | 5d606bf |
| 2026-11-12 | 0d24be2 | R12-05b：Showcase 主题/缩放 + 3 尺寸视觉矩阵；集成 61/61 | reactor 全绿 | 0d24be2 |
| 2026-11-12 | 0d24be2 | R12-05b：Showcase 主题/缩放 + 3 尺寸视觉矩阵；集成 61/61 | reactor 全绿 | 0d24be2 |
| 2026-11-12 | 6cbe5c7 | R12-06a：迁移引擎（隔离/幂等/回滚/对账）；集成 60/60 | 6cbe5c7 | 6cbe5c7 |
| 2026-11-12 | f690ffb | R12-05a：凭证工作台 UI；集成 55/55 | f690ffb | f690ffb |
| 2026-11-12 | a536af3 | R12-04：VoucherReadPort + 合成凭证 + 12 类负例；集成 54/54 | a536af3 | a536af3 |
| 2026-11-12 | 60fead1 | R12-03：财务审计 + FinanceMetrics + 金标准 6 项；集成 48/48 | 60fead1 | 60fead1 |
| 2026-11-12 | 4cc49cc | R12-01e：稳定字段 ID/迁移/错误反馈；R12-01 整体 DONE；集成 42/42 | reactor 全绿 | 4cc49cc |
| 2026-11-12 | 47d84ad | R12-01d：删除 legacyRun、设计器 Stage 截图；集成 39/39 | reactor 48/39 全绿 | 47d84ad |
| 2026-11-12 | 8735e2a | R12-01c：列序/列宽/另存为/重命名；集成 38/38；正式 1297 全过 | reactor 48/38 全绿 | 8735e2a |
| 2026-11-12 | c288728 | R12-01b：设计器（分组/小计/合计/方案/分页）；集成 36/36 | reactor 全绿 | c288728 |
| 2026-11-12 | 50210d2 | R12-01a：25 数据集全部真实执行；集成 31/31、原型 48/48 | reactor 全绿 | 50210d2 |
| 2026-11-12 | 0aa7739 | R12-02b：原型全量委托共享算法；包迁移、依赖白名单与负向隔离 | reactor 全绿（共享 11/集成 26/原型 48） | 0aa7739 |
| 2026-11-11 | 7d76dc7 | R12-02a 共享算法模块 + R11 统一（共享 9 + 集成 26 全过） | p5-modern verify 35/35 | 7d76dc7 |
| 2026-11-11 | 本次 | 建立 final-delivery 总控与检查点 | 无 | 51a6f01 |

## 恢复点

- 当前 HEAD：以 `git log -1` 为准（本行之后为 R12-06b 提交）。
- 工作区仅 3 个 R6/R7 遗留修改 + 1 个证据 PNG 差异，未提交。
- 下一步：安装生命周期脚本准备（WiX 阻塞）或 D-08～D-11 政策选项，见 RESUME_GUIDE。
| 日期 | 提交 | 内容 | 验证 | 备注 |
|---|---|---|---|---|
| 2026-11-14 | c06bdc1+ace087d | V1.0 期初全链路：总账凭证/冲销/重建/GUI（9+1 测试） | 正式 1306/0/0/21 | 期初 ISOLATED_VERIFIED |
| 2026-11-14 | eae3e4b..a309691 | D-11=B 账龄正式侧+UI+CSV；金向量对账 | 正式 1309/0/0/22；集成 145/0/0 | 含 COST 门禁前基线 |
| 2026-11-14 | 0a97c78..8e97c1a | D-08/09/10 毛利与周转正式侧+UI；金向量对账；台账 | 正式 1314/0/0/22；集成 149/0/0 | — |
| 2026-11-14 | 1726ad7..1b11876 | V2.0：统一报表审计+COST 门禁 fail-closed+应付账龄+Gateway 状态+报表中心商贸 4 Tab；架构测试抓到 Money 违规已修 | 正式 1316/0/0/22；集成 150/0/0；GUI E2E 1/0/0（含统一入口断言） | GAP-1..5 全闭环 |
| 2026-11-14 | 本轮 | 阶段四/五：ZIP 候选重建（sourceCommit=1b11876 家族）+ 双部署隔离 + 中文空格路径 + 打包 jar 探针 10/10 | PORTABLE_ARCHIVE_BUILT；RC_PROVENANCE_VERIFIED；PORTABLE_DEPLOYMENT_VERIFIED；ZIP_CAPABILITY_PROBE_PASS | 候选=最新 HEAD |
| 2026-11-15 | 6096dd8..486f6d5 | V3.1：D1 存储故障注入+FX 后台缺陷修复+UI 备份恢复 E2E；D2 空账本不变量；D3 凭证穿透服务+溯源钻取；D4 字节级可重现构建（JAR/app-image/ZIP）；候选重建 1291d45 | 正式 1328/0/0/23；集成 150/0/0；探针 17/17；PORTABLE_DEPLOYMENT_VERIFIED | FINAL 仍 INCOMPLETE（Gate 0/MSI/多用户待批待验） |
| 2026-11-15 | f00965c..2efbd3f | V3.3：G0V2-13 本地 CVE 持续机制（计划任务）；G0V2-19 非 Java 门禁扩展；G0V2-17 链式证据封印；G0V2-15 计划+脚本+干跑；符合性矩阵 20 控制；25 数据集就绪矩阵；B1 v2 + 审计 V2 | 门禁 15/15；CVE 25/25 0 known；封印 1083 行链验证；应用源码零变更 | 状态维持 B1=PENDING_USER_DECISION / FORMAL_ACCESS=DISABLED / GATE0=NOT_APPROVED |

| 2026-11-15 | 9c4f6f5..af6d3cd | V3.4.1：G0V2-14 双层污点+例外治理；G0V2-18 许可证审计/声明/候选重建；G0V2-20 历史 finding 逐项+注入回归；G0V2-13 CVE 例外门禁；G0V2-15 环境复核；全域缺口登记；业务定向复核；B1 V3/审计 V3 | 门禁 22/22；覆盖 40 sink；全库 625 文件；许可证 32/32；CVE 例外 10/10+三路径；业务 24+151；候选双部署 PASS；封印 1712 项 | B1=PENDING_USER_DECISION / FORMAL_ACCESS=DISABLED / GATE0=NOT_APPROVED |

| 2026-11-16 | ee69923..f40f8c6 | V4.0：报表正确性 P0；25 数据集隔离适配；现代数据集浏览器与统一隔离入口；Temurin 运行时切换与 ZIP 重建；CVE 计划触发实测 | 报表 29；p5 204/0/0/0；ZIP 201 项 699ff510…；PORTABLE_DEPLOYMENT_VERIFIED | 状态维持 B1=PENDING / FORMAL_ACCESS=DISABLED / GATE0=NOT_APPROVED / FINAL_RELEASE=PENDING |

| 2026-11-16 | 644d026..（V4.1–V4.5） | FormalWorkspaceView 复用层；25 集导出/筛选/206 行验收；DecisionParameters 参数化；正式服务 57 项测试 | 模块 16/0/0/0；服务层 57/0/0/0 | GUI 子集重跑按用户暂停；状态 B1=PENDING / FORMAL_ACCESS=DISABLED / GATE0=NOT_APPROVED |

| 2026-11-17 | 8a8d654..d661c66（V4.6） | 多字段排序（SortSpec/空值/迁移）+ 设计器 UI；六空数据集真实业务夹具并逐集升级 VERIFIED；1005 行大数据与导出值级；打印复核 | 全 reactor 270/0/0/0；BSG_OK sqlSinks=0 semgrep=0；封印 3860 项 head e4921a12… | 状态维持 B1=PENDING / FORMAL_ACCESS=DISABLED / GATE0=NOT_APPROVED / FINAL_RELEASE=PENDING |

| 2026-11-17 | dec90b4..157fe80（V4.7）+ V4.8 | V4.7：智能库存引擎九件套 + 正式事实构建器 + 决策中心（A–H/追溯/采纳草稿）；V4.8：统一产品壳（导航/首页驾驶舱/跨模块/重启/撤权）+ 隔离集成候选文档组 | V4.7 引擎 48 + 场景 10 + GUI 2；V4.8 壳 3；全 reactor **322/0/0/0** | 状态维持 B1=PENDING / FORMAL_ACCESS=DISABLED / GATE0=NOT_APPROVED / FINAL_RELEASE=PENDING / Q9 未决 |

| 2026-11-17 | 1f3ffa8..（V4.9+V5.0） | V4.9：全业务链金向量/并发/权限（修复 D49-01 越权）/报表边界/智能库存/故障注入/真实 Stage（修复 D49-02 退出竞态）/性能；V5.0：当前 HEAD 重建便携候选（两次构建一致）+ 双部署/中文路径/许可证/安全门禁 + V49/V50 文档组 | formal-isolated **55/0/0/0**；全 reactor **339/0/0/0**；ZIP `21386f6b…` 两次一致；`RC_PROVENANCE_VERIFIED`；`PORTABLE_DEPLOYMENT_VERIFIED`；`PORTABLE_UNICODE_PATH_VERIFIED`；BSG/G0V2-14/OSV PASS | 状态维持 B1=PENDING / FORMAL_ACCESS=DISABLED / GATE0=NOT_APPROVED / FINAL_RELEASE=PENDING / Q7/Q9 未决 |

| 2026-11-17 | 51af658..（V5.1） | 独立审计：最终 JAR 确认不含现代工作台/25 数据集/决策中心；修正包内过时用户指南并重建候选；新增恢复中断窗口审计测试；V51 九份审计/决策文档 | formal-isolated **56/0/0/0**；现代 reactor **340/0/0/0**；新 ZIP `e32d7e87…` 两次一致；`RC_PROVENANCE_VERIFIED`；`PORTABLE_DEPLOYMENT_VERIFIED`；`PORTABLE_UNICODE_PATH_VERIFIED`；ZIP 载荷冒烟 exit 0；LicenseAudit 32/32 + Temurin OK + 13 PNG REVIEW | 状态维持；F-V51-01（恢复中断窗口 P2）已记录并缓解；C/D/E、Q7、Q9、G0-1、R7 仍待用户 |

| 2026-11-17 | 22d9f7b..（V6.0） | 恢复状态机+启动守卫；现代工作台/25 数据集/决策中心正式载荷；Q7 确认；2.1.0 可重现现代依赖；数据集 CSV 导出；真实 A4 打印到 PDF；V6 文档 | 正式全量 **1342/0/0/23**；现代 reactor **340/0/0/0**；ZIP `468add90…` 两次一致（206 项）；JAR `d247724e…`；`RC_PROVENANCE_VERIFIED`（243/0）；双部署/Unicode/页面冒烟 PASS；LicenseAudit 37/37；OSV 0 | C/Q7 已批准并落地；D/E、B 仍待用户；真实双用户/G0-1 BLOCKED；R7-EXC-001 待审 |

| 2026-11-17 | f328646..（V6.1） | 十项独立审计；修复撤权旧成本/迟到计算结果；数据集分组及初始化修复；25 集全管线；恢复矩阵 12；1h 稳定性；手册/决策/人工验收计划；重建候选 | 正式 **1347/0/0/23**；现代 reactor **341/0/0/0**；ZIP `b505f475…` 两次一致（206 项）；JAR `1db8b956…`；provenance 243/0；双部署/Unicode/页面冒烟 PASS；LicenseAudit 37/37；1h 57 844 轮/31MB/线程 5 | 状态：ENGINEERING_COMPLETE + FINAL_AUDIT_COMPLETE + RELEASE_CANDIDATE_VERIFIED + READY_FOR_MANUAL_ACCEPTANCE；D/B/E/R7/G0-1 待用户/外部；3h/多 DPI/磁盘满 NOT_VERIFIED |
| 2026-11-18 | 0850f7e..（V6.1 可用性补丁） | 字号 150/175/200%；主要弹窗随字号放大；登录窗口小屏高 DPI 自适应；库存权限保存前自动 PIN 验证；监听器异常隔离；手册/验收 T31 更新 | 正式 **1350/0/0/23**（新增 3）；ZIP `465a1d77…` 两次一致（206 项，77 228 649 字节）；JAR `b4d3a7a9…`；provenance 243/0；双部署/Unicode/页面冒烟 PASS；LicenseAudit 37/37；Mimosa INCONCLUSIVE | 状态仍 `RELEASE_CANDIDATE_VERIFIED + READY_FOR_MANUAL_ACCEPTANCE + FINAL_RELEASE_PENDING_USER_APPROVAL`；未访问真实账本；D/B/E/R7/G0-1 不变 |
