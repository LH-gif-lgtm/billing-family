# R6-05：P5-1 原型隔离复核
**PASS（原型范围）**，未改原型。隔离镜像使用独立 POM 重跑 14/14（10 合成边界、4 真实 Stage），又用 `mvn -o -B -f p5-prototype/pom.xml javafx:run` 独立启动，验证窗口标题为“Billing · 商贸工作台（合成数据原型）”，正常关闭，构建退出 0。
原型直接运行依赖 OpenJFX，JUnit 仅测试；无 root POM 父子依赖、正式类或 SQLite Driver。原型的 classpath 负例验证正式 AppContext/Database/SQLite 不存在，生产原型源码不含 JDBC、文件/网络、子进程或真实目录访问 API。运行点检实际原型 JVM：命令无 sqlite 或正式 billing.jar；加载的本机 sqlite 模块 0；该 PID TCP 项 0。点检不是系统级持续句柄跟踪；未将其描述成所有瞬态事件证明。
四个 Stage 用例包含角色切换、仓权限、无成本、只读、报表恢复和新状态重启清空。账本、发行、日志目录逐文件哈希比较见资产报告。未读正式数据库内容作应用测试，也未改授权/日志/迁移。

用缓存的 `maven-dependency-plugin:3.8.1:tree` 离线解析成功：运行依赖仅 JavaFX controls → graphics → base（21.0.12 与 Windows 构件）；JUnit Jupiter 5.12.2 及其传递依赖仅 test scope。默认插件 3.7.0 离线缺两项插件依赖，已由显式版本重跑，不改 POM。
