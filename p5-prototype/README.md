# Billing 商贸工作台 · P5-1 演示
在仓库根目录运行：
```powershell
mvn -f p5-prototype/pom.xml javafx:run
```
项目独立，需 Java 21 与 Maven。命令不启动正式 Billing。所有身份与金额为合成数据，关闭即清空修改；不连接数据库、不生成业务文件、不改变 Gate 0。测试：`mvn -f p5-prototype/pom.xml verify`。真实 JavaFX 测试可显式设 `P5_PROTOTYPE_STAGE=true`；归档截图时另设 `P5_PROTOTYPE_CAPTURES` 到独立目录（只写合成窗口 PNG）。

## 演示场景

顶栏“场景”菜单可切换 10 个隔离演示场景：全新空账本、正常经营、销售旺季、库存积压、低库存补货、应收逾期、供应商付款、大量退货、多仓调拨、财务异常排查。只有演示管理员可切换；切换只重建当前内存状态，不写文件、不连接真实账本。
