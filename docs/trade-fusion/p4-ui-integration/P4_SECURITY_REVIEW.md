# P4_SECURITY_REVIEW

- 结论：**静态扫描 0 命中；生产 GUI/权限未验收**
- Mimosa：`scan-2026-11-07T08-57-59.788Z-ec4db9b60d6f`
- seal：`sha256:11ccd5c9cdedc11f1683fc775f9aa164378262be9e141b19da5bb3a49d21f7da`
- findings：0；依赖 13 包 0 命中

## 1. 代码安全

- 新增 UI 只读；未执行库存/成本/凭证写操作。
- Repository 只读查询使用固定 SQL，无字符串拼接用户输入。
- 未在 Controller 中写 SQL。
- 未创建商贸操作员、未冒用 `operatorId`。
- 未复制库存/成本/核销算法。

## 2. 数据边界

- P4 测试使用 JUnit `@TempDir` 数据库。
- 工作台运行于应用数据库；只读。
- 未连接真实 `%LOCALAPPDATA%\Billing` 做测试。
- 未修改受保护资产（6/6 哈希一致）。

## 3. 残余风险

| 风险 | 状态 |
|---|---|
| 商贸操作员会话绑定 | OPEN |
| 写 UI 权限门禁 | NOT_IMPLEMENTED |
| Windows SID/ACL | NOT_VERIFIED |
| 符号链接测试 | 2 skipped |
| 真实 GUI 安全验收 | NOT_VERIFIED |
| 依赖扫描 | 0 命中（非绝对） |

## 4. 结论

```text
静态扫描：PASS（0 命中）
只读 UI：PASS
敏感写操作：NOT_OPENED
生产安全：BLOCKED
```
