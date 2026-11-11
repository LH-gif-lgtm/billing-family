# P5-R10 隔离与安全报告

## 隔离边界（自动化验证）

`SyntheticBoundaryTest` 11 项通过，强制检查 `p5-prototype/src/main/java`：

- 无 `com.billing.*` 正式类路径引用；
- 无 `java.sql`、JDBC、SQL 字符串；
- 无网络（URL/Socket/HttpClient）；
- 无文件 IO（java.nio.file/Files/Paths）、无 ProcessBuilder；
- 无 `%LOCALAPPDATA%\Billing`、`billing.db`、`dist/Billing`、`release-personal` 引用；
- 数据提供器缺失时构造函数拒绝，不会回退正式数据库。

## 本轮新增代码的边界

`DecisionData/DecisionMath/DecisionForecast/DecisionEngine/DecisionPages` 仅使用集合、`BigDecimal`、`LocalDate` 与 JavaFX UI 组件；未新增第三方依赖、未写文件、未联网。需求历史由固定种子生成，不读取外部数据。

## 权限安全

- 数据层拒绝：无 COST 时 `capital()` 与成本数据集抛 `SecurityException`；仓库输入先过滤。
- READ_ONLY：模拟/处理/保存按钮禁用；报表导出禁用。
- 隐藏列不等于权限：成本字段在数据进入决策层前被置空，不是 UI 隐藏。

## 安全门禁事实

- 仓库级 Git 门禁继续生效：`6debea5` 提交实际检查 14 个 Java 文件并通过（高危阻断模式）。
- ZCode 会话层 `scanner_enobufs` 兼容放行提示仍存在，属密封插件会话缓冲限制，不能作为安全结论，也不否定仓库级门禁。
- Mimosa deep 扫描本轮未重新执行；R9 封印结论（0 findings、coverage=partial、callEdges=0）继续有效并单独记录。
- Gate 0：BLOCKED（G0-1 引擎跨文件覆盖、G0-2 Windows 符号链接）；R10 原型验收不放行生产接入。

## 未覆盖

- 真实系统级故障（磁盘满、网络盘）、真实 Windows DPI、真实用户数据迁移；均不在原型范围。
- 未做内存攻击面/反序列化测试：原型无外部输入通道。
