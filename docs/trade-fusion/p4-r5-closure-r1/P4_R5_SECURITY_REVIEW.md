# P4-R5 安全复核

## 1. 独立扫描

```text
工具：Mimosa deep security scan
scanId：scan-2026-11-09T04-20-12.282Z-8814f0ab9416
seal：sha256:fe01b03de9ca6e2f1fd90827906fd7782195a644259517c076f5c88998e24232
findings：0
依赖风险：0 个受影响包（completion=completed）
```

边界：静态/依赖扫描，不执行项目业务逻辑；`verdictEffect=none`。0 findings 不等于绝对安全。

## 2. 手工复核

- 库存写路径集中在 `TradeDocumentService` 的过账/冲正；未发现 UI 直接 UPDATE 余额。
- 新 SQL 全部固定字面量 + 绑定参数；V17 视图无动态 SQL。
- 库存单据会话绑定、防冒用、自审禁止、仓范围、拒绝审计已接入。
- 成本/导出单独权限；无权限时列清零/导出拒绝。
- 导出 CSV 只写用户选择路径；不写受保护目录。
- 凭证/密码不写日志、报告、CSV、Git。
- XML/配置解析仍拒绝 DOCTYPE/ENTITY，不启用外部实体。

## 3. 残余风险

- Git Hook `scanner_enobufs` 仍 `NOT_VERIFIED`；独立 Mimosa 0 findings 不等于 Hook 通过。
- 未做远程渗透、恶意插件、供应链投毒演练。
- 总览在 Service 层分页，10k 数据可接受；更大规模需下推 SQL。
- 性能/视觉为单机结果，不是安全边界。

## 4. 结论

独立 Mimosa：0 findings；依赖公告：0。在上述范围内安全复核通过；残余项已单列，不宣称“绝对安全”。
