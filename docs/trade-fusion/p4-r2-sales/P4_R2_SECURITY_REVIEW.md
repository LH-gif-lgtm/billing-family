# P4_R2_SECURITY_REVIEW

## 1. Mimosa 独立深度扫描

```text
scanId: scan-2026-11-07T12-37-55.778Z-6a9b2e12b2e4
seal: sha256:1d78c14c1e8fa36fbabf9d2b1a4001da4fd2089641a7f7f6d1dbca932208a58e
findings: 0
依赖风险: 0 个受影响包（completion=completed）
```

## 2. Git Hook

本地提交前 Git Hook 返回 `scanner_enobufs`，未提供完整 Hook 扫描结论。

因此：

- 不能宣称 Hook 扫描通过；
- 上节是独立 Mimosa 扫描，不是 Hook 结果；
- 独立扫描 findings=0，Hook 完整覆盖未知；
- 后续可用时应重新运行完整 Hook 审计。

## 3. SQL 与参数绑定

- 新增应收/收款查询全部使用 `?` 绑定参数。
- 客户、状态、日期、LIMIT 均参数化。
- 未使用拼接、format、f-string 组装 SQL。
- 订单筛选沿用采购已验证的固定 SQL。

## 4. 身份与职责分离

- 销售审核人来自 `SecuritySession.requireCurrent()`。
- 页面不能输入审核人。
- 制单人/提交人不能审核。
- 未绑定/停用/冒用 operatorId 拒绝。
- 销售出库使用当前绑定操作员。
- 收款/核销使用当前绑定操作员。

## 5. 事务与幂等

- 销售订单创建/编辑/提交/审核/退回事务化。
- 销售出库：幂等 + 事务 + 库存/成本/应收同事务。
- 收款：幂等 + 事务 + 收款单/资金流水/审计/业务事件同事务。
- 核销：幂等 + 事务 + 分配/收款已分配/应收余额/审计同事务。
- 并发由公平写锁串行化。

## 6. 敏感信息

- 未在日志、报告、截图写入 PIN/密码/密钥。
- GUI 登录截图不显示 PIN 内容。
- 未连接真实家庭账本。
- 未运行旧 MDB。

## 7. 政策边界

- 页面显示 `TEST_POLICY_V1 / TEST`。
- 未自动确定增值税、含税/未税或折扣口径。
- 未生成正式会计/税务声明。
- 退款/冲正未开放写操作。

## 8. 结论

```text
SQL 注入：未发现
身份冒用：拒绝
自审：拒绝
敏感信息落盘：未发现
生产数据写入：无
独立 Mimosa findings：0
依赖风险：0
Git Hook：NOT_VERIFIED（scanner_enobufs）
```
