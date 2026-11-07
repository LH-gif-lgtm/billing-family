# P4_R1_R2_SECURITY_REVIEW

## 1. Mimosa 深度扫描

最终扫描：

```text
scanId: scan-2026-11-07T11-26-38.018Z-34a6a0aef18e
seal: sha256:49257a4919bf8aaea1bdc5fae0555e4fcb4848df3e041f3fa8a0c79be6dfd23e
findings: 0
依赖风险: 0 个受影响包（completion=completed）
```

## 2. 消息钩子

本轮本地提交前，Git hook 返回 `scanner_enobufs`，未提供完整 Hook 扫描结论。

因此：

- **不能宣称 Hook 扫描通过**；
- 上节是独立 Mimosa 深度扫描结果，不是 Hook 结果；
- 独立扫描 findings=0，但 Hook 的完整覆盖情况未知；
- 后续提交仍应在可用时重新运行完整 Hook 审计。

## 3. SQL 与参数绑定

- 所有新增查询/更新 SQL 均为固定字面量。
- 采购筛选使用 `?` 绑定参数：编号、供应商、状态、日期、制单人、审核人、LIMIT/OFFSET。
- 未使用字符串拼接、`String.format`、f-string 组装 SQL。
- `updateStatus` 辅助方法接收的 SQL 是类内固定常量，不接受外部输入。
- 动态 SQL 片段不存在。

## 4. 身份与权限

- 审核人来自 `SecuritySession.requireCurrent()` → `identityId` → `biz_operator.identity_id`。
- 页面不能输入审核人 ID。
- Controller 不能指定审核人。
- 自审/提交人自审由 Repository 与 Service 双重拒绝。
- 未绑定、停用、冒用 operatorId 均拒绝。
- Billing 身份绑定仍要求 `FamilyRole.ADMIN`。
- V13 唯一索引防止同一 Billing 身份绑定多个商贸操作员。

## 5. 敏感信息

- 未在日志、报告、CSV、截图中写入 PIN/密码/密钥。
- GUI E2E 的 PIN 只存在于测试代码与登录控件内存；截图不显示 PIN 输入内容。
- 未记录真实个人账本数据。
- 未连接真实 `%LOCALAPPDATA%\Billing`。

## 6. XML / 外部实体

- 本轮未新增 XML 解析路径。
- 未启用外部实体。
- 未处理不可信 XML 输入。

## 7. 数据隔离

- 所有自动化测试使用 `TempDb.freshDatabase` 临时账本。
- GUI E2E 使用 `Files.createTempDirectory("billing-p4r2-gui-")`。
- 未打开根 `data/billing.db` 写连接。
- 未执行生产迁移。

## 8. 事务与并发

- 订单编辑、提交、审核、退回均在 `TxManager` 事务中。
- 收货在幂等执行器与事务中完成。
- 并发写入由公平锁串行化。
- 多行收货在创建单据前完成全部校验；任一行失败整单回滚。

## 9. 结论

```text
SQL 注入：未发现
身份冒用：拒绝
自审：拒绝
敏感信息落盘：未发现
生产数据写入：无
Mimosa findings：0
依赖风险：0
```
