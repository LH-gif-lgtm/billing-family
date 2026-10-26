# 第四阶段审查后定向修复报告

日期：2026-10-26（Asia/Shanghai）。分支：`phase4-local-intelligence`。

## 1. 范围与结论

以 zcode 后的 `2f2db51b9b2f08d9701a8291b9711eaafd5b440b` 为基础，保留其日志依赖和局部CSS修复。修复启动入口、记录事实和回归缺口，不重做UI、不改算法/权限/Schema、不更新正式便携包。

最终完整回归 **783 项通过、失败0、错误0、跳过0，BUILD SUCCESS**。本轮修复可交付；第四阶段仍待正式封存决定，完整安全扫描、系统级DPI及发布前人工业务复核不能据此标记通过。没有创建 `billing-phase4-complete`，没有进入第五阶段。

## 2. 修复内容

### 启动器

- 旧默认入口只把新主JAR复制到旧便携包，仍从旧配置加载POI/日志等依赖；新入口构建当前JAR并使用Maven实际解析的 **runtime** 依赖清单，不使用旧dist库或通配符。
- 每次在忽略入库的 `target/launch/<编号>/` 建立主JAR副本及Java参数文件，处理中文、空格和长路径，不覆盖正式包。
- 默认通过原有 `jpackage.app-path` 机制沿用便携目录配置和数据位置；用户自定义路径及不可写回退规则仍由AppPaths处理。`--source` 明确提示使用项目根目录规则，不静默切换账本。
- `--packaged` 明确打开现有旧发布；`--check` 不构建/启动；`--prepare-only` 构建并检查依赖但不开应用、不初始化账本。失败不回退启动旧版。
- 两个中文文件名入口的内容改为ASCII，并用 `.gitattributes` 固定CRLF，修复cmd换行/编码问题。保留应用原有单实例锁。
- 不保证构建工具离线首次运行：缺少本地缓存时Maven需要取得依赖。产品运行本身仍完全离线。

### UI及文档

- 保留洞察按钮的现有主题token和CSS修复，只更正“在后台线程创建按钮”的注释：分析结果回调在JavaFX线程创建节点。
- 新增浅色/深色、普通/悬停的真实Button皮肤Text对比度断言，阈值至少4.5:1；通过监听卡片实际插入等待异步完成，而不是假定固定界面脉冲后已经生成。
- 更正原“完成标签存在、已在标签目标上回归”记录，保留原文供追溯，当前标签缺失事实明确写出。
- PIN重置说明限定为另一位管理员完成近期二次验证；备份不是解锁方法，恢复可能覆盖较新记录。修正默认账本路径说明。
- Logback1.5.13只明确覆盖登记的两条2024公告，不声明全部组件风险闭合。

## 3. 实际验证

| 检查 | 实际结果 | 范围说明 |
| --- | --- | --- |
| 修改前 `mvn -B verify` | 775/0/0/0，2026-10-26 14:18:36 | 不冒称clean verify |
| UI+初版启动器专项 | 38/0/0/0，19:45:45 | 2项新UI测试、当时5项启动器测试；不与完整回归相加 |
| 最终启动器专项 | 6/0/0/0，19:58:49 | 实际执行PowerShell及两个bat，临时中文/空格路径，假工具，不碰真实账本 |
| 最终 `mvn -B clean verify` | **783/0/0/0，20:02:56，2分02秒** | 单次完整构建；775+2项UI+6项启动器 |
| `mvn -B "-Dtest=Phase4FSnapshotTool" test` | 1/0/0/0，19:54:39，34张输出 | 单独截图工具，不计入783 |
| 实际入口 `打开记账.bat --check` | 退出0，无cmd解析错误 | 不打开账本 |
| 实际Maven `--prepare-only` | 退出0，已产生JAR和精确classpath | 构建失败不启动旧包，dist不改 |
| JVM运行依赖探针 | 2.0.0-phase4-rc1 / Schema2；POI5.4.1、compress1.27.1、Logback1.5.13、JavaFX21.0.12 | 使用生成参数与同样的隐藏进程启动方式；只替换主类为只读探针，JavaFX成功初始化，不调用账本初始化 |

开发过程中新增启动器测试曾发现输出编码、多个同名工具匹配和PowerShell模块可用性问题；实际bat检查也发现LF解析问题，均修复后复测。新增测试的编译拼写错误也已修正。未删除/放宽测试，以上最终成功结果不混入失败尝试。

本轮没有用默认入口打开真实账本来验证登录。真实UI由隔离临时账本的Stage截图及既有UI回归验证；不将依赖探针描述为真实用户业务验收。

日志留在忽略目录/文件：`build-post-review-full-final.log`、`build-post-review-focused.log`、`build-launcher-final.log`、`build-post-review-screenshots.log`、`build-launcher-prepare-final.log`。完整构建的Surefire XML位于 `target/surefire-reports/`，clean会重建该目录。

## 4. 截图

见[34张截图索引及SHA256](../screenshots/phase4-final-acceptance/README.md)。本次重跑真实Stage截图工具并检查首页浅色、深色与150%大字号；3张首页图与原图字节一致，确认zcode颜色修复已经在图中体现。其余31张保持历史图，未虚构新增图像。

入口中文和合成金额显示完整，大字号可以滚动。洞察卡右侧留白仍登记为P2，不在本轮重设计；Scene截图不含整个应用外壳，更不是系统级150%DPI物理抓屏。

## 5. 数据安全与产物

- 未调用真实账本初始化、恢复或迁移，不改Service、Repository、算法或阶段二权限代码。
- 最终准备运行主JAR SHA256：`57519DDE91B9311D6804F163C02B31161AE061FAAF02770FFBA047CDEAEBD73C`。后续重新构建可能改变哈希。
- 原正式 `dist/Billing/app/billing.jar` 前后均为 `30C2A8DCCABDEDC672F92DFF01579314FD9AAE2365F975575C20ECD4D9C3221D`；旧正式包不能被称为已发布新版本。
- 已跟踪路径及本轮待提交变更检查未发现真实SQLite/WAL/SHM、备份、日志、密钥、用户配置或凭据；新测试只含临时工具和合成数据。运行日志、classpath本机路径及临时JAR不入Git。
- 本轮未重跑Mimosa/全量漏洞库扫描，不将路径/差异检查冒称完整安全认证；scanner_enobufs与partial/inconclusive边界保留。

## 6. 修改文件与检查点

- `.gitattributes`、`打开记账.bat`、`启动Billing.bat`、`tools/launch/Start-Billing.ps1`。
- `src/main/resources/css/base.css`（仅注释）。
- `src/test/java/com/billing/app/LatestLauncherTest.java`、`src/test/java/com/billing/ui/ColorContrastTest.java`、`src/test/java/com/billing/ui/Phase4EIntelligenceUiTest.java`。
- `docs/使用说明.md`、`docs/PROJECT_STATUS.md`、`docs/phase4/README.md`、`docs/phase4/BILLING_V2_PHASE4_FINAL_ACCEPTANCE.md`、本报告、截图索引。

安全检查点为包含本报告的提交；可用 `git log -1 --format=%H -- docs/phase4/BILLING_V2_PHASE4_POST_REVIEW_REPAIR.md` 精确定位。其父基线为上述 `2f2db51`，不是正式完成标签。实际哈希在交付回复中给出，避免在提交内容内自引用尚不存在的哈希。
