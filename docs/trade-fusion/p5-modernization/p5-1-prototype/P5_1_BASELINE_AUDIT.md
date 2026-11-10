# P5-1 P0：工程接管
起点 `c4b8b82f722c7ae646ff643148d2461068c92d19`，分支 `feature/trade-fusion-p4-r1-closure`。Git 无已跟踪改动或暂存项，已有 47 条未跟踪条目（验收目录、历史证据、P5 草稿等）留原处。根 Maven 是正式单体构建，无 modules；本机 JDK 21.0.11、Maven 3.9.9，根 POM JavaFX 21.0.12。V17 迁移文件与 R5 报告在仓库内，未读取正式数据库。成本口径沿用封存决定，不在原型复算。原严格 Gate 0 与安全门禁仍 BLOCKED。
正式首页 `DashboardController` 延续家庭驾驶舱；商贸 `TradeWorkbenchController` 有库存/采购/销售等多层 Tab、独立权限与工作流；`ThemeManager` 经正式应用桥接并关联其显示设置，不能复用会话或主题持久化。已确认既有 `TradeGuiE2ETest` 是真实 Stage、环境变量启用。没有运行正式 UI；正式测试在仅包含跟踪源码、工具、启动脚本的临时副本上运行，测试账本由其夹具生成。
决策：`p5-prototype/pom.xml` 独立，无父 POM、根依赖、根启动入口或根构建改动。应用 classpath 只带 JavaFX 和独立原型；无 SQLite/JDBC、仓储接口、联网和文件出口。页面与操作通过同一合成内存边界；任何空注入或没有模拟会话均默认拒绝。截图由测试工具对真实 Stage 捕获，不接管前台鼠标键盘。
