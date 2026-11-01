# PHASE 5 权限矩阵

> 状态：P5-0 导入修复、P5-1 报表授权测试已落地；P5-2/P5-3 UI/导出/打印矩阵待补。

## 1. 角色与数据

| 角色 | FAMILY | PERSONAL_SHARED | 本人 PRIVATE | 他人 PRIVATE |
| --- | --- | --- | --- | --- |
| ADMIN | 可见 | 可见（非访客） | 可见 | 仅显式授权 |
| MEMBER | 可见 | 可见（非访客） | 可见 | 仅显式授权 |
| GUEST | 可见 | 按现有规则 | 可见 | 仅显式授权 |

管理员不是超级数据读取者；角色不自动解锁 PRIVATE。

## 2. 报表/导出/打印

所有报表、图表、导出、打印、下钻必须：

- 使用 actor 显式传入的 `FamilyFinanceService`/`AuthorizedFinanceQueryService` 路径；
- 在 SQL 或现有授权查询内过滤；
- 不得在 UI 隐藏按钮代替服务端权限；
- 不得通过合计、差额、期初/余额变化反推隐藏金额；
- 后台任务不得重新读取当前会话，旧 actor 结果不得回写新身份。

## 3. 已有测试

| 测试 | 覆盖 |
| --- | --- |
| `FamilyFinanceAuthorizationTest` | 管理员/成员私人账户/预算/目标/交易/统计/导出 |
| `ExportActorBindingTest` | CSV/XLSX actor、切换吊销、旧请求 |
| `SessionRaceSecurityTest` | 切换/吊销/失败阶梯、10 特权操作 |
| `PrivilegedGuardNegativeTest` | 特权操作守卫矩阵 |
| `CategoryAuthorizationTest` | 分类写权限 |
| `IntelligenceAuthorizationTest` | 智能分析授权/撤权/退出 |
| `ImportAuthorizationTest` | P5-0 导入账户/资源归属 |
| `ReportAuthorizationTest` | P5-1 报表汇总/分类/账户流/失效会话 |

## 4. 待补矩阵

角色 × 可见性 × 授权 ×：

- 汇总/分类/成员/账户/年度/预算；
- CSV/XLSX/打印/PDF/图片；
- 下钻；
- 后台任务/身份切换/撤权；
- 汇总反推测试。

## 5. P5-0 导入修复摘要

- 预览仅解析 actor 可见账户；
- 文件账户列不能解析到他人 PRIVATE；
- 写入前逐行复核账户可见性；
- 导入交易建立 `resource_access`（家庭账户 FAMILY，其他 PRIVATE，owner=actor）；
- 管理员仍受 ADMIN + 近期二次验证；
- 历史孤立导入记录未自动回填，待诊断/确认修复工具。
