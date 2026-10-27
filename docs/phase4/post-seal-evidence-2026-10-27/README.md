# 第四阶段封存后验收补证工作记录

日期：2026-10-27（Asia/Shanghai）。本轮仅文档与证据，不开发新功能。

## 1. 现场与边界

- 分支：`phase4-local-intelligence`。
- 开工 HEAD / 被复核代码：`7c8814c377f67a17434687fe3f99c4a36dbb03e7`；开工工作区干净。
- 既有 annotated tag：`billing-phase4-complete`，tag 对象 `ccd51e4985d7176122d4545953173335b0d4a73b`，目标同上。未删除、移动、覆盖或重建标签。
- 补证将作为该标签之后的文档提交；文档提交不是新的程序版本。最终提交哈希由交付回复及 `git log -1 -- docs/phase4/post-seal-evidence-2026-10-27` 定位，避免在提交正文中伪造自身哈希。
- 未启动应用，未连接真实数据库，未运行迁移，未修改 POM/业务代码/测试代码/正式发行包。Schema 保持 V2。
- 最新已有完整回归：`final4.log`，2026-10-27 00:15:14 +08:00，783/0/0/0，BUILD SUCCESS；81 份当前 XML 合计同数。已归档日志摘要、哈希、各套件及用例名到 `test-record-index.json`，没有提交原始环境属性或敏感运行日志。
- 该测试结束于提交创建时间 00:41:08 之前；日志不内嵌源代码提交证明，因此准确说法是“封存前工作树的已有回归记录”，不是“提交后在 HEAD 重新执行”。本轮没有重跑测试，不把历史结果冒充本轮执行。

## 2. 本轮命令与输出

实际执行（Maven Dependency Plugin 3.8.1，均 BUILD SUCCESS；没有构建/运行测试）：

```powershell
mvn -B dependency:tree '-Dverbose' '-DoutputType=json' '-DoutputFile=docs/phase4/post-seal-evidence-2026-10-27/dependency-tree.json'
mvn -B dependency:tree '-Dverbose' '-DoutputFile=docs/phase4/post-seal-evidence-2026-10-27/dependency-tree-verbose.txt'
mvn -B dependency:tree '-Dscope=runtime' '-DoutputType=json' '-DoutputFile=docs/phase4/post-seal-evidence-2026-10-27/runtime-tree.json'
```

第一次未给带点号的 -D 参数加引号，PowerShell 参数解析使 Maven 报 Unknown lifecycle phase ".json"，未得到依赖结果；随后以上带引号命令成功，失败尝试不算验证通过。

完整树包含测试依赖；运行依赖清单及引入路径见 `runtime-inventory.json`。运行依赖去重按 groupId/artifactId/version，不把 JavaFX win classifier 与无 classifier 重复计入公告数量，共 **26 个坐标**。测试框架与 Maven 插件未纳入本次运行依赖 OSV 查询，不能宣称覆盖整个构建供应链。

版本仲裁与重复省略保留在 verbose 原文中：
- Log4j API 经 POI/POI-OOXML 的 2.24.3 请求被 dependencyManagement 统一到 2.25.5；**不是 Jackson 引入**。
- commons-codec：POI 请求 1.18.0，最终为 1.17.1。
- commons-io：Compress 请求 2.16.1，最终为 2.18.0。
- commons-lang3：Compress 请求 3.16.0，直接依赖 3.18.0 获胜。
- slf4j-api：桥接及 Logback 请求 2.0.17，直接依赖 2.0.16 获胜。
- 重复边按 Maven 规则省略；并不表示所有依赖请求版本原来相同。以上保留现有解析，不擅自升级。

## 3. 当前准确版本 OSV 查询

来源：[OSV querybatch API](https://google.github.io/osv.dev/api/)。请求 `osv-request.json`，响应 `osv-response.json`。
查询时间：2026-10-27T08:19:07.2770361Z；HTTP 200，26 个请求对应 26 个结果，无下一页标记。
只发送公开 Maven 坐标/版本，没有上传源码、账本或个人数据。

响应每项为空对象，含义是**本次 OSV 查询未返回匹配公告**，不是“组件不存在漏洞”，不是 Mimosa 扫描，也不覆盖未收录公告、未知漏洞或真实业务利用链。
这是本轮新证据，不能倒推旧扫描的 1 包/4 公告身份，也不能将之前错误短名查询作为当前版本依据。

| Maven 坐标 | 实际版本 | 关系 | 本次 OSV 返回 |
| --- | --- | --- | --- |
| `org.openjfx:javafx-controls` | 21.0.12 | 传递 | 未返回匹配公告 |
| `org.openjfx:javafx-graphics` | 21.0.12 | 传递 | 未返回匹配公告 |
| `org.openjfx:javafx-base` | 21.0.12 | 传递 | 未返回匹配公告 |
| `org.openjfx:javafx-fxml` | 21.0.12 | 传递 | 未返回匹配公告 |
| `org.xerial:sqlite-jdbc` | 3.53.4.0 | 直接 | 未返回匹配公告 |
| `com.fasterxml.jackson.core:jackson-databind` | 2.18.11 | 直接 | 未返回匹配公告 |
| `com.fasterxml.jackson.core:jackson-annotations` | 2.18.11 | 传递 | 未返回匹配公告 |
| `com.fasterxml.jackson.core:jackson-core` | 2.18.11 | 传递 | 未返回匹配公告 |
| `com.fasterxml.jackson.datatype:jackson-datatype-jsr310` | 2.18.11 | 直接 | 未返回匹配公告 |
| `org.apache.poi:poi-ooxml` | 5.4.1 | 直接 | 未返回匹配公告 |
| `org.apache.poi:poi` | 5.4.1 | 传递 | 未返回匹配公告 |
| `org.apache.commons:commons-math3` | 3.6.1 | 传递 | 未返回匹配公告 |
| `com.zaxxer:SparseBitSet` | 1.3 | 传递 | 未返回匹配公告 |
| `org.apache.poi:poi-ooxml-lite` | 5.4.1 | 传递 | 未返回匹配公告 |
| `org.apache.xmlbeans:xmlbeans` | 5.3.0 | 传递 | 未返回匹配公告 |
| `commons-io:commons-io` | 2.18.0 | 传递 | 未返回匹配公告 |
| `com.github.virtuald:curvesapi` | 1.08 | 传递 | 未返回匹配公告 |
| `org.apache.logging.log4j:log4j-api` | 2.25.5 | 传递 | 未返回匹配公告 |
| `org.apache.commons:commons-collections4` | 4.4 | 传递 | 未返回匹配公告 |
| `org.apache.commons:commons-compress` | 1.27.1 | 直接 | 未返回匹配公告 |
| `commons-codec:commons-codec` | 1.17.1 | 传递 | 未返回匹配公告 |
| `org.apache.commons:commons-lang3` | 3.18.0 | 直接 | 未返回匹配公告 |
| `org.slf4j:slf4j-api` | 2.0.16 | 直接 | 未返回匹配公告 |
| `org.apache.logging.log4j:log4j-to-slf4j` | 2.25.5 | 直接 | 未返回匹配公告 |
| `ch.qos.logback:logback-classic` | 1.5.34 | 直接 | 未返回匹配公告 |
| `ch.qos.logback:logback-core` | 1.5.34 | 传递 | 未返回匹配公告 |

## 4. 旧版本已登记的 21 条公告复核

下表严重性采用 OSV 返回的 database_specific.severity，不凭标题“代码执行”自行升级等级。
本次逐 ID 重新取得公告字段：编号、别名、发布时间、修改时间、严重性、包坐标、受影响范围/版本、修复事件和引用来源，归档到 `historical-advisories-1/2/3.json`。
两项首次超时，保留失败记录；`historical-advisories-retry.json` 中重试成功，最终21项均取得详情。文件为选择字段的结构化归档，不冒称完整原始响应。
表中范围为同一 Maven 坐标的公告范围（左闭右开，0 表示此前版本起点），不同维护线须分别阅读；JSON 保留所有分支、版本列表及评分。当前版本影响判断同时参考范围与本次准确版本查询，不使用字符串字典序比较版本。

| 公告 / CVE | 当前包 / 版本 | 来源等级 | 公告受影响范围（右端即修复版本） | 当前解析版本结论 |
| --- | --- | --- | --- | --- |
| [GHSA-25qh-j22f-pwp8](https://osv.dev/vulnerability/GHSA-25qh-j22f-pwp8) / CVE-2025-11226 | `ch.qos.logback:logback-core` / 1.5.34 | MODERATE | [1.4.0, 1.5.19); [0, 1.3.16) | 本次准确版本查询未匹配 |
| [GHSA-jhq6-gfmj-v8fx](https://osv.dev/vulnerability/GHSA-jhq6-gfmj-v8fx) / CVE-2026-10532 | `ch.qos.logback:logback-core` / 1.5.34 | LOW | [0, 1.5.34) | 本次准确版本查询未匹配 |
| [GHSA-p47f-322f-whfh](https://osv.dev/vulnerability/GHSA-p47f-322f-whfh) / CVE-2026-9828 | `ch.qos.logback:logback-core` / 1.5.34 | LOW | [0, 1.5.33) | 本次准确版本查询未匹配 |
| [GHSA-qqpg-mvqg-649v](https://osv.dev/vulnerability/GHSA-qqpg-mvqg-649v) / CVE-2026-1225 | `ch.qos.logback:logback-core` / 1.5.34 | LOW | [0, 1.5.25) | 本次准确版本查询未匹配 |
| [GHSA-3pjw-73gf-8qr5](https://osv.dev/vulnerability/GHSA-3pjw-73gf-8qr5) / CVE-2026-59888 | `com.fasterxml.jackson.core:jackson-databind` / 2.18.11 | MODERATE | [2.15.0, 2.18.8); [2.19.0, 2.21.4) | 本次准确版本查询未匹配 |
| [GHSA-5gvw-p9qm-jgwh](https://osv.dev/vulnerability/GHSA-5gvw-p9qm-jgwh) / CVE-2026-59889 | `com.fasterxml.jackson.core:jackson-databind` / 2.18.11 | MODERATE | [2.19.0, 2.21.5); [2.0.0-RC1, 2.18.9); [2.22.0, 2.22.1) | 本次准确版本查询未匹配 |
| [GHSA-5jmj-h7xm-6q6v](https://osv.dev/vulnerability/GHSA-5jmj-h7xm-6q6v) / CVE-2026-54515 | `com.fasterxml.jackson.core:jackson-databind` / 2.18.11 | MODERATE | [3.1.0, 3.1.4); [2.8.0, 2.18.9); [2.19.0, 2.21.5); [2.22.0, 2.22.1) | 本次准确版本查询未匹配 |
| [GHSA-cxp5-3px4-pw24](https://osv.dev/vulnerability/GHSA-cxp5-3px4-pw24) / CVE-2026-91777 | `com.fasterxml.jackson.core:jackson-databind` / 2.18.11 | HIGH | [2.19.0, 2.21.7); [2.5.0, 2.18.11); [2.22.0, 2.22.3) | 本次准确版本查询未匹配 |
| [GHSA-gx83-3vf8-gh7j](https://osv.dev/vulnerability/GHSA-gx83-3vf8-gh7j) / CVE-2026-83557 | `com.fasterxml.jackson.core:jackson-databind` / 2.18.11 | MODERATE | [2.11.0, 2.18.10); [2.19.0, 2.21.6); [2.22.0, 2.22.2) | 本次准确版本查询未匹配 |
| [GHSA-hgj6-7826-r7m5](https://osv.dev/vulnerability/GHSA-hgj6-7826-r7m5) / CVE-2026-54514 | `com.fasterxml.jackson.core:jackson-databind` / 2.18.11 | MODERATE | [2.0.0, 2.18.8); [2.19.0, 2.21.4); [3.0.0, 3.1.4) | 本次准确版本查询未匹配 |
| [GHSA-j3rv-43j4-c7qm](https://osv.dev/vulnerability/GHSA-j3rv-43j4-c7qm) / CVE-2026-54512 | `com.fasterxml.jackson.core:jackson-databind` / 2.18.11 | HIGH | [2.10.0, 2.18.8); [3.0.0, 3.1.4); [2.19.0, 2.21.4) | 本次准确版本查询未匹配 |
| [GHSA-q4xh-88c3-wmh7](https://osv.dev/vulnerability/GHSA-q4xh-88c3-wmh7) / CVE-2026-68497 | `com.fasterxml.jackson.core:jackson-databind` / 2.18.11 | HIGH | [2.14.0, 2.18.10); [2.19.0, 2.21.6); [2.22.0, 2.22.2) | 本次准确版本查询未匹配 |
| [GHSA-rmj7-2vxq-3g9f](https://osv.dev/vulnerability/GHSA-rmj7-2vxq-3g9f) / CVE-2026-54513 | `com.fasterxml.jackson.core:jackson-databind` / 2.18.11 | HIGH | [2.10.0, 2.18.8); [2.19.0, 2.21.4); [3.0.0, 3.1.4) | 本次准确版本查询未匹配 |
| [GHSA-vvgp-rfg2-7rr6](https://osv.dev/vulnerability/GHSA-vvgp-rfg2-7rr6) / CVE-2026-77310 | `com.fasterxml.jackson.core:jackson-databind` / 2.18.11 | MODERATE | [2.0.0, 2.18.9); [2.19.0, 2.21.5); [2.22.0, 2.22.1) | 本次准确版本查询未匹配 |
| [GHSA-wjgm-6hv5-3cvf](https://osv.dev/vulnerability/GHSA-wjgm-6hv5-3cvf) / CVE-2026-19032 | `com.fasterxml.jackson.core:jackson-databind` / 2.18.11 | MODERATE | [2.8.0, 2.18.10); [2.19.0, 2.21.6); [2.22.0, 2.22.2) | 本次准确版本查询未匹配 |
| [GHSA-wv8q-qhhj-9h54](https://osv.dev/vulnerability/GHSA-wv8q-qhhj-9h54) / CVE-2026-91776 | `com.fasterxml.jackson.core:jackson-databind` / 2.18.11 | HIGH | [2.0.0, 2.18.11); [2.19.0, 2.21.7); [2.22.0, 2.22.3) | 本次准确版本查询未匹配 |
| [GHSA-72hv-8253-57qq](https://osv.dev/vulnerability/GHSA-72hv-8253-57qq) / CVE-2026-18401 | `com.fasterxml.jackson.core:jackson-core` / 2.18.11 | MODERATE | [2.19.0, 2.21.1); [2.15.0, 2.18.6) | 本次准确版本查询未匹配 |
| [GHSA-7hhh-6rmp-j9qf](https://osv.dev/vulnerability/GHSA-7hhh-6rmp-j9qf) / CVE-2026-89425 | `com.fasterxml.jackson.core:jackson-core` / 2.18.11 | HIGH | [2.19.0, 2.21.7); [2.22.0, 2.22.3); [2.8.0, 2.18.11) | 本次准确版本查询未匹配 |
| [GHSA-p6pp-m3f8-5c89](https://osv.dev/vulnerability/GHSA-p6pp-m3f8-5c89) / CVE-2026-89407 | `com.fasterxml.jackson.core:jackson-core` / 2.18.11 | HIGH | [2.17.0, 2.18.11); [2.19.0, 2.21.7); [2.22.0, 2.22.3) | 本次准确版本查询未匹配 |
| [GHSA-r7wm-3cxj-wff9](https://osv.dev/vulnerability/GHSA-r7wm-3cxj-wff9) / CVE-2026-68494 | `com.fasterxml.jackson.core:jackson-core` / 2.18.11 | HIGH | [0, 2.18.8); [2.19.0, 2.21.4) | 本次准确版本查询未匹配 |
| [GHSA-qv9r-c865-cp47](https://osv.dev/vulnerability/GHSA-qv9r-c865-cp47) / CVE-2026-49844 | `org.apache.logging.log4j:log4j-api` / 2.25.5 | MODERATE | [2.13.1, 2.25.5); [2.26.0, 2.26.1) | 本次准确版本查询未匹配 |

Jackson 2.17.2 → 2.18.11 是跨次版本升级，不是同一补丁线。本轮不重复修改依赖。

官方交叉参考（本轮读取，查询日2026-10-27）：
- [Apache Compress 安全公告](https://commons.apache.org/proper/commons-compress/security.html)：CVE-2024-25710（1.3～1.25.0）、CVE-2024-26308（1.21～小于1.26.0）均在1.26.0修复；当前1.27.1在这两项已列受影响范围之外。不能推导未知公告为零。
- [Apache POI 安全指导](https://poi.apache.org/security.html)：复杂恶意文档仍可能消耗内存/CPU，不能因为库查询为空就认定任意外部表格安全。当前版本5.4.1及真实引入路径见依赖树。
- 各 GHSA 的项目公告与 NVD 等引用保留在上述 JSON 的 references。本轮未独立跑 NVD 全量扫描，未做 Maven Central 二进制签名/供应链认证。

## 5. Mimosa：旧材料有效性与本轮不可用

本轮可调用工具目录无 Mimosa；`Get-Command mimosa` 未找到命令，没有猜测或安装非受支持扫描接口。**本轮未执行 deep 扫描**。
旧报告目录：`docs/phase4/security-scan-c047538/`；其 scan-manifest/findings/coverage 三个实际 SHA256 与 seal.json 中声明一致，记录在 `existing-evidence-index.json`。只验证文件完整性，不声称独立验证扫描器签名或语义正确性。

- 扫描器 mimosa 0.1.0；scanId `scan-2026-10-26T15-14-47.509Z-eb87fbb30604`。
- 原 SUMMARY/交付方将目标归为 c047538；manifest 本身不含 Git SHA，所以提交绑定仍依赖交付者陈述。它不是本次7c8814c重新扫描。
- selected/parsed=726/726，readFailures/parseFailures=0，无截断。
- completeness=partial，runStatus=inconclusive；威胁模型 partial，entryPoints/principals/authorizationSurfaces=0；路径分析 not_applicable，functions/callEdges/traces=0；跨文件可达性仍有缺口。不得把“文件全部解析”解释为威胁模型和调用图完整。
- 没有可核实的完整源文件路径清单，不能由726自行推断唯一生产源文件覆盖数量。
- 唯一 HIGH：`finding:92dd04c939017ca684b47795`，`tools/ui-capture/postprocess.py:109`。
- 人工数据流更正：第24行 CAPTURE_DIR 来自 sys.argv[1]；第109行拼接 reference 文件路径。不是“完全固定常量路径、没有命令行输入”。本机开发者主动选择目录的截图后处理工具，尚无证据显示产品运行时或远程不可信输入能调用该工具；原产品不适用裁定仅限该边界，不否认CLI路径可控，也不删除 HIGH 原记录。若未来将该工具暴露给不可信调用方，应重新评估路径限制。
- 原扫描“1包/4条”无包名明细，**身份仍无法直接证明**；不能因当前某包恰有4条历史公告就认定一致。
- hook 的 scanner_enobufs 未证明修复；独立查询成功不等于 hook 修复。

## 6. 真实 UI / 人工操作证据矩阵

本轮采用任务书允许的“核实既有材料，未完成项明确登记并等待用户决定”路径。未新启动 JavaFX，未生成新截图，未声称用户已接受限制。

已有材料：
- `final4.log`：2026-10-27 00:15:14 完整回归；`Phase4EIntelligenceUiTest` 28例、`LatestLauncherTest` 6例、`AppLaunchTest` 2例，以及权限/撤销/会话回归，可逐用例在 test-record-index.json 复核。
- `snap-final2.log`：2026-10-26 23:57:30 Stage工具1例成功。早于依赖升级后的完整回归，不能证明其运行依赖与封存目标完全相同。
- 已有34张Scene/Stage图片与11张manual-review图片，逐文件SHA256归档。源代码工具明确 large150 是应用字号，不是Windows DPI。
- 截图索引仍说明31张保留10月25日图、3张dashboard于26日复取；后续口述“34张全新归档”缺少逐张生成来源绑定。本轮不靠文件修改时间证明截图运行版本。
- 抽查 manual2-after-enter.png：窗口右侧/底部不完整且存在桌面其他元素。11张 manual-review 作为操作尝试历史保留，**不作为完整、无遮挡全页面通过证据**。没有删除或修改旧图片。
- 交付记录声称已完成PIN设置→登录→主界面→智能中心空态；当前归档不能独立完整重放该操作链。本轮只记“交付方报告完成，端到端证据待补”，不冒称本轮亲自完成。

| 核验项目 | 已有可核实证据 | 人工验收当前状态 |
| --- | --- | --- |
| 启动及版本 | LatestLauncherTest / AppLaunchTest 历史通过；当前POM/依赖树2.0.0-phase4-rc1，Schema V2未修改 | 最新封存依赖的真实桌面版本显示待人工确认 |
| 登录、退出、成员切换 | UI回调失效/成员清理及权限测试历史通过；交付方登录陈述 | 连续真实操作、注销再登录、切换身份未完成 |
| 智能中心五个标签 | allFiveTabsRenderAndSummarySeparatesActualFromForecast、历史34图 | 逐标签点击、焦点/滚动完整操作未完成 |
| 实际/预测/数据不足 | 对应自动化断言和空态/历史月图片 | 真实账本合成数据对照操作未完成 |
| 预算建议、异常、健康展开 | expandCollapseIsARealInteraction、展开态图片 | 各类型卡片逐项手工展开/收起待复核 |
| 无权限、撤销、会话失效 | revokedGrant / logoutBetweenComputeAndRender / revision等历史用例 | 真实窗口跨成员授权撤销与旧结果不可见待复核 |
| 深色及应用150%字号 | darkTheme / largeFont自动化和历史截图 | 当前封存依赖组合的交互待人工确认 |
| Windows150% DPI | 交付记录说明自动化坐标失败；应用字号图不作替代 | 未完成，不能宣称通过 |
| 对话框及主要业务操作 | 783回归覆盖若干真实服务/UI操作，非完整人工流程 | 完整键盘、边界及危险操作确认待复核 |

### 给人工验收者的具体步骤（只用隔离合成账本）

1. 按现有启动器说明准备独立源码/运行副本，确认 jpackage.app-path、配置目录、数据目录全部指向隔离副本；不直接双击默认指向真实账本的入口进行破坏性测试。不要复用不明来源PIN或声称有万能密码。
2. 在Windows“设置→系统→屏幕”确认150%缩放，记录物理分辨率、窗口逻辑尺寸、JavaFX输出缩放；保持应用无遮挡，截图不裁去关键按钮，也不后期放大冒充DPI。
3. 记录操作者、时间、目标commit、运行JAR及依赖清单/hash；登录管理员，依次打开5个标签，切换个人/家庭公开口径，展开/收起预算建议、风险依据和健康指标。
4. 对照合成数据确认实际金额和预测区间分开、样本不足不显示虚假数值；切深色及150%字号，检查完整金额/焦点/滚动/对话框。
5. 切普通成员和访客；对合成私人数据先无授权、再显式授权、再撤销，检查返回/标签缓存/后台回调不显示旧数据；退出后再次进入敏感页必须拒绝。
6. 在合成账本验证主要操作/取消/二次验证（不得对真实账本做恢复或删除）。逐项记录预期、实际、截图文件名、问题等级。
7. 若仍无法操作/截图，填“未完成/无法验证”，不要填通过。提交记录给用户决定补做或接受限制。

## 7. 唯一状态、提交历史与待决定项

本轮未发现新的确认可利用阻断级安全问题，但依赖元数据查询不是代码深扫或可利用性证明。
既有标签确实存在；“标签存在”与“所有人工验收都已完成”是两个不同事实。
待用户决定：是否补齐原生DPI、逐标签及权限真实操作；是否要求在可用Mimosa环境重新对封存提交deep扫描。尚未得到用户接受这些限制的确认。

真实提交顺序：
`d528dd4 → 0cc0897 → 1d0b915 → 2f2db51 → c047538 → 324b774 → 7c8814c → 本轮补证文档提交`。
本轮不更改旧标签目标，不更新dist，不进入第五阶段。

最终自查与文件哈希清单见后续 `artifact-hashes.json` 和 `safety-check.json`。只提交本目录证据及最终验收报告，不将真实账本、运行日志、PIN或用户配置带入Git。

保护性文件指纹的边界：首次大体积清单经工具返回时中段被截断，不能用截断后的数据宣称209个文件全量前后校验。排除含截断标记的无效记录后，162个可用基线记录均与收尾一致（包括正式JAR及枚举到的账本/配置文件）；其余47个运行时文件仅取得收尾哈希，缺少本轮可用前值。没有把传输截断误报为文件被改动；本轮实际命令无发行包/账本写入操作。外部未枚举路径不在此证明范围。
