# H7 安全、权限、竞态与全量回归

> 日期：2026-11-01
> 分支：`phase5-professional-reports`
> 项目全量结果：**950 tests / 0 failures / 0 errors / 2 skipped / BUILD SUCCESS**
> 独立克隆结果：**950 / 0 / 0 / 2 / BUILD SUCCESS**
> T12-A/T12-B：**NOT TESTED（SKIPPED）**，未提权、未开启 Developer Mode。
> Mimosa：**partial / inconclusive**，未声明“安全认证通过”。

---

## 1. 全量回归（当前工作区）

```bat
mvn -B clean verify
```

- Surefire XML：105 个 `TEST-*.xml`
- 汇总：950 tests / 0 failures / 0 errors / 2 skipped
- 跳过：
  - `BackupPathMigrationReconciliationTest.t12InternalSymbolicLinkWithMatchingShaIsRejected`
  - `BackupPathMigrationReconciliationTest.t12ExternalSymbolicLinkWithMatchingShaIsRejected`
- 构建：BUILD SUCCESS，生成 `target/billing.jar`。

这是 H1–H5 代码、H6 验收工具与 H7 修复后的最终全量基线。

---

## 2. 独立克隆

```bat
git clone --no-hardlinks <project> %TEMP%\billing-h7-clone-20261101
cd %TEMP%\billing-h7-clone-20261101
mvn -B clean verify
```

- 克隆 HEAD：`5e4fb8d fix(print): avoid money-field false positives ...`
- Surefire XML：105 个
- 汇总：950 / 0 / 0 / 2
- 构建：BUILD SUCCESS
- 工作区：clone 后 `git status` 无源码修改（仅构建产物 target，被忽略）。
- 结论：测试不依赖工作区未提交文件、不依赖本机 `target/classes`。

---

## 3. 安全 / 权限测试

当前安全包共 11 个测试类，109 个用例，全部通过：

| 测试类 | 用例 |
| --- | ---: |
| `AuditIdentityTest` | 8 |
| `BackupSettingAuditTest` | 12 |
| `CategoryAuthorizationTest` | 23 |
| `ExportActorBindingTest` | 10 |
| `FamilyFinanceAuthorizationTest` | 6 |
| `FamilySecurityTest` | 13 |
| `ImportAuthorizationTest` | 4 |
| `PrivilegedGuardNegativeTest` | 12 |
| `ReportAuthorizationTest` | 1 |
| `RoleChangeSessionSecurityTest` | 9 |
| `SessionRaceSecurityTest` | 11 |
| **合计** | **109** |

覆盖到：

- ADMIN / MEMBER / GUEST 与 FAMILY / PERSONAL_SHARED / PRIVATE；
- 管理员不自动获得成员 PRIVATE；
- 隐私授权/撤销后，交易详情与报表可见性同步变化；
- 导入预览/执行按 actor 可见账户；
- 导出 actor 绑定；
- 角色降级、会话撤销、身份切换竞态；
- 报表缓存键包含 actor/session/role/数据版本；
- 报表 `periodComplete` 对隐藏交易给 false（`ReportStructuralTest`）。

H6 的候选 JAR 业务链又额外验证了：

```text
管理员看不到成员 PRIVATE → 授权账户+交易后可看 → 撤销后再次不可看
```

---

## 4. 竞态 / 取消 / 旧结果丢弃

- `SessionRaceSecurityTest` 11 项通过；
- `RoleChangeSessionSecurityTest` 9 项通过；
- 报表工作台：`requestTicket` / `sectionTicket` + session generation + actor 复核；
- 切换身份、期间、页签、刷新时旧任务结果不交付；
- 导出/打印交付前再次校验 actor/generation；
- 取消是协作式的：JDBC 查询本身不保证立即中断，但结果不会交付。

---

## 5. 离线 / 依赖

- `ArchitectureTest` 10 项通过，包括节点/网络代码扫描；
- 候选包运行期 32 个 JAR，无测试依赖；
- 候选包 CLI `check --full` / `stats` 通过（见 H6）；
- `dist` 正式包与 Phase 4 标签未修改。

---

## 6. 未解决 / 残余

1. **T12-A/T12-B**：Windows 无符号链接创建权限，测试 SKIPPED；未提权、未修改系统策略。NOT TESTED。
2. **Mimosa**：工具多次返回 partial/inconclusive，且提交前常见 `scanner_enobufs` 警告；未声明项目安全认证通过。
3. 未做第三方依赖 CVE 在线查询（离线环境）；版本固定、运行期依赖已核对，但不等于完整 CVE 结论。
4. 未做渗透测试、模糊测试或真实恶意文件样本测试。
5. 报表缓存为进程内 LRU（32 条）；未做跨进程缓存，也不应跨身份共享。

**H7 结论：** 功能/权限/竞态/回归基线通过（950/0/0/2），独立克隆通过；T12 与 Mimosa 仍为 NOT TESTED/PARTIAL。
