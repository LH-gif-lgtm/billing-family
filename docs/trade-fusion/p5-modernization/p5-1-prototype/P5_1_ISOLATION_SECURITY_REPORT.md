# P5-1：隔离审计
- 独立 Maven 坐标 `com.billingprototype:p5-workbench-prototype`，独立 `com.billingprototype.PrototypeApp`，无 parent/modules 连接；运行依赖仅 OpenJFX（JUnit 为测试）。
- 源码权限边界是 `SyntheticBusinessRepository` + `SyntheticPermissionProvider` + `SyntheticSessionProvider`；缺失任一项时默认拒绝。单仓只读本仓，猜测调拨/订单不能绕过权限；无成本身份返回空成本投影；只读角色的操作由 Repository 拒绝，不是只隐藏按钮。
- 负例用类加载验证正式应用、数据库类、SQLite Driver 不在 classpath；另检查原型生产源码没有正式包、SQL、网络、文件 API、进程或真实账本路径引用。原型运行没有文件选择器、持久化或导出 API；只有 opt-in 测试在明确指定的证据路径写合成 PNG。
- 不启动或连接正式发行或真实账本；按本轮禁止读取正式账本要求，不重新读取数据库内容来算指纹。Git 对比正式源码、根 POM、迁移、根启动器无变化；P5-0 的历史资产核验只作为历史记录，不冒充本轮复测。正式回归只在临时源码镜像用测试夹具。
- Gate 0 与整体安全门禁仍 BLOCKED；原型不继承任何生产接入许可。这里的测试也不等于针对 Windows 文件或整个正式应用的安全认证。
