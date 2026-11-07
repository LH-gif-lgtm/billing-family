# R5_SECURITY_SCAN_REPORT

- Mimosa deep scan：`scan-2026-11-07T08-37-17.580Z-9ef6901c69be`
- seal：`sha256:a3b3e1aebb47c90e5eafd39a4c24d3ed8fc255253b6029a4abb65abd907d7dc6`
- `findingCount: 0`
- 依赖：13 包，0 命中，0 unknown
- 扫描边界：静态、非运行时

## 1. 结论

```text
独立 Mimosa 扫描：0 findings
依赖检查：0 命中
绝对安全：不能宣称
```

Git hook 的 `scanner_enobufs` 若再次出现，只表示 hook 未得到完整结论；本报告是独立复跑结果，不冒充 hook 通过。

## 2. 残余风险

- 扫描不覆盖运行时、Access 解析器、Windows ACL/SID 行为；
- Python ETL 仍是参考实现；
- 明文业务 CSV 在文档目录；
- 生产备份/恢复未演练；
- 符号链接未验证。

## 3. 结论

```text
静态扫描：PASS（0 命中）
运行时安全：NOT_VERIFIED
生产安全验收：BLOCKED
```
