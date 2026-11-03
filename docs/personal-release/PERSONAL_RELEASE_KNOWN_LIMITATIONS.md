# 个人版已知限制（PERSONAL RELEASE KNOWN LIMITATIONS）

- 日期：2026-11-04
- 性质：如实声明。以下限制不影响个人版"今天可用"，但不允许被表述为已解决。

---

## 1. 隔离评级与双用户状态

- Windows 用户隔离整改后的最终安全评级仍为 **PARTIAL**（见
  `docs/windows-user-isolation-remediation/FINAL_SECURITY_ACCEPTANCE.md`）；
- **真实双 Windows 标准用户登录测试未执行（BLOCKED）**：两个沙箱标准账户密码不可用，
  按纪律未重置密码、未用 JVM 模拟。本个人版不声称"多用户隔离已完整实测认证"；
- 双用户场景的结论目前基于：ACL 授权层证据 + 真实 NTFS/JNA 守卫集成测试 + 合成 SID
  的跨用户恢复拒绝测试 + 每用户数据根/锁架构。提供两个可登录账户后可补齐实测。

## 2. 迁移与旧数据

- **未迁移**：家庭真实账本仍留在旧 `dist/Billing/data`（旧布局）。新个人版打开的是
  `%LOCALAPPDATA%\Billing` 下的**新账本**（当前含 4 笔标注"个人版验收-可删除"的
  验收账单，余额 1500.00；用户可自行作废/保留）；
- GUI 内迁移向导未实现；跨设备/跨用户"导入他人账本"流程未实现
  （跨 SID 备份恢复当前一律拒绝，这是刻意的安全行为）；
- 若源目录 ACL 不安全，`migrate-legacy` 会正确拒绝——需先由可信人员收紧源权限。

## 3. 回归中的既有 UI 时序偶发（非本次整改引入）

本轮验证中出现 3 例 UI 时序敏感失败，均经对照实验确认与隔离整改无关：

| 测试 | 现象 | 对照证据 |
| --- | --- | --- |
| `TxnEditInteractionTest.saveWithIncompleteFormDoesNotFreezeThePage` | clean verify 1 次；对话框脉冲计数 1≠0 | 同代码隔离重跑 7/7 绿 |
| `Phase4EIntelligenceUiTest.coldStartFirstForecast…`（克隆首轮） | 30s await 超时 | 与前台打包并发运行（CPU 争抢）；次日轮换为其他用例 |
| `Phase4EIntelligenceUiTest.pendingRefreshAndFastTabSwitchesCoalesce` | expected 1 was 0 | **在未整改基线 `b060efd` 的独立 worktree 上复现同一失败（同断言同值）**——决定性证明为既有问题 |

其他 990 项测试（含全部金额/权限/备份/CLI 逻辑）在每轮运行中全绿。
两例 CLONE 失败轮换出现、孤立重跑即绿，符合负载敏感偶发特征。

## 4. 功能与产品边界（延续 2.1.0 既有声明）

- 打印异常场景未全部验证；EXE 未签名（首次运行 Windows 可能提示未知发布者）；
- 仅 app-image 便携目录，无 MSI/卸载器/更新器；卸载程序目录不影响
  `%LOCALAPPDATA%\Billing` 数据（备份仍在，删除数据目录即彻底删除）；
- 外部数据变化约 2 秒轮询；500K 取消连续命中率受限；
- T12 两个符号链接测试保持 SKIPPED（Windows 权限），未改为 PASS。

## 5. 安全边界提示

- 不要把 `release-personal/Billing` 或任何程序目录当作数据存储位置——数据只在
  `%LOCALAPPDATA%\Billing`；
- 不要把导出的 CSV/XLSX 放到公共/共享目录（明文金额）；
- PIN 是账本内部第一道门；文件级安全依赖 NTFS ACL（当前用户私有根）。
