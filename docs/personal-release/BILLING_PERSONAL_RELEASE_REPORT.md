# BILLING 2.1.0 — LIMITED PERSONAL RELEASE REPORT

- 日期：2026-11-04
- 分支：`security/windows-user-isolation-v1`（代码 `03839a1`，文档 `0bb372d`，验收测试随本次提交）
- 发行范围：**个人使用版（Limited Personal Release）**，仅面向当前 Windows 用户本人
- 结论：**GO — 个人使用版交付完成**；真实双 Windows 用户登录测试的 BLOCKED 状态如实保留，不作为本发行阻断项

---

## 1. 发行物

| 项 | 值 |
| --- | --- |
| 发行目录 | `release-personal/Billing/`（97 MB，独立于旧 `dist/Billing`） |
| Billing.exe | `0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91` |
| app/billing.jar | `124fb674a050c69525355017e42b51820b33f164a7af784eb7d4b7527ee2cb8c` |
| 完整性清单 | `SHA256SUMS.txt`，187 项全部校验通过（含 release-personal 副本复验） |
| 构建来源 | `tools/package/package.bat` 全新 staging（`target/package-staging`），未复用旧 dist |
| 卫生门禁 | data/backup/export/logs/temp/config/metadata 七目录全空；无 *.db/*.csv/*.xlsx/*.log/*.gz；无 junit/opentest4j/apiguardian |

## 2. 执行结果对照任务书

| 阶段 | 结果 |
| --- | --- |
| P0 基线 | 分支/提交/工作区核实；无 Billing.exe 运行；dist 三哈希与 Phase 4 基线逐字一致（EXE `91278cf4…` / JAR `a10e6148…` / CFG `dc792320…`），真实账本 471040 字节 + 8 个备份原样保留 |
| P1 个人数据安全 | 全部 PASS（见 `PERSONAL_DATA_SECURITY_ACCEPTANCE.md`） |
| P2 旧账本保护 | 未删除/未覆盖/未认领/未迁移；UNKNOWN_OWNER 阻断与受控迁移机制保持 |
| P3 最终构建 | 187 文件 SHA 全 OK；无用户数据；无测试依赖 |
| P4 真实个人环境 12 步 | **PASS**（见 §3） |
| P5 最终回归 | `mvn -B clean verify` 992/1/0/2；克隆 992/1–2/0/2（失败均为既有 UI 时序项，已在基线 `b060efd` 上复现同一失败，证明非本次整改引入；详见 `PERSONAL_RELEASE_KNOWN_LIMITATIONS.md` §3） |
| P6 交付 | 本目录五份文档 |

## 3. P4 十二步真实环境验收（PASS）

运行位置：**当前用户真实 `%LOCALAPPDATA%\Billing`**（installDir 指向临时目录，同时验证“程序位置不决定数据位置”）。

| # | 步骤 | 方式 | 结果 |
| --- | --- | --- | --- |
| 1 | 首次启动 | 生产路径解析 + 真实 Database.open；另以打包 exe 冒烟（见 §4） | PASS |
| 2 | 创建/打开个人账本 | 真实用户根打开既有个人账本 | PASS |
| 3 | 登录 | initializeCredential + authenticate + switchTo（PIN 设置/登录对话框同一服务路径），PIN=246810 | PASS |
| 4 | 新增收入 1000.00 | **真实 GUI**：加载真实 `txn_edit.fxml` + 真实控制器，切换「收入」分段开关，填金额/分类/账户/备注，点真实「保存」按钮 | PASS |
| 5 | 新增支出 250.00 | 同上（支出侧，分类餐饮） | PASS |
| 6 | 查看余额 | 现金 = 初始+1000−250 | PASS |
| 7 | 查看报表 | ReportQueryService.summary（报表页同一服务），本月含验收收支 | PASS |
| 8 | 导出 CSV/XLSX | ExportService（导出按钮同一服务）→ 用户私有 export 目录，内容含验收金额 | PASS |
| 9 | 备份 | BackupService → 私有 backup 目录，integrityOk | PASS |
| 10 | 恢复测试备份 | 先 GUI 再记 +40，恢复后余额回退（回滚有效） | PASS |
| 11 | 重启 | 关闭连接后 Database.open 重新打开 | PASS |
| 12 | 金额与数据完整性 | 账单数/余额回到备份点；database_uuid 不变；owner_sid 仍为当前 SID | PASS |

账本影响（隔离测试数据，均标注可识别）：个人账本现有 4 笔验收账单（两轮验收对），
余额 1500.00；备份/导出目录留有验收产物。真实家庭账本（dist 内）**零接触**。

## 4. 最终候选真实 exe 冒烟（PASS）

候选复制到共享可写 `%TEMP%`（审计中的攻击位置）+ 私有测试 LOCALAPPDATA：
退出码 0；**程序目录 0 个数据文件**；DB/自动备份/三份日志/app.properties/JNA 本地库
全部落在用户根；`error.log` 0 字节。冒烟产物已清理。

## 5. 停止条件核对

未发现数据库损坏、金额错误、私人数据泄露、备份恢复数据丢失或候选污染
→ 按 §五完成交付，保留已知 P2/P3（`PERSONAL_RELEASE_KNOWN_LIMITATIONS.md`），
不开新开发阶段。

## 6. 发行边界（已遵守）

- 未覆盖旧 `dist/Billing`；未删除/修改任何原数据库与备份；
- 未自动修改真实账本 ACL 或所有权；未执行 Push/公开发布/签名/正式 Tag。
