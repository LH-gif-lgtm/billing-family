# P4_R5_SECURITY_REVIEW

## 1. 独立扫描

```text
工具：Mimosa deep security scan
scanId：scan-2026-11-08T09-47-31.269Z-1de421808c52
seal：sha256:f94bd6a92073a02d198d996ae3ebbc05e26e8f9fef3d8e1b985d8544a51831d1
findingCount：0
packagesScanned：13
matchedAdvisories：0
```

边界：静态分析，不执行项目业务逻辑；`verdictEffect=none`。

## 2. 手工复核

- V15 迁移只追加表/可空列，未重建采购/销售/退货表。
- 新 SQL 使用静态字面量和绑定参数。
- 调拨/领料/报损/盘点子单据均通过正式 Service，不直接 UPDATE 库存。
- 审核人/制单人分离在 Service；UI 审核统一走 `approveOperation`。
- 所有库存作业写审计；调拨在途仓是系统仓，不默认选中。

## 3. 未验证

- Hook `scanner_enobufs`：`NOT_VERIFIED`。
- 未做细粒度库存权限矩阵、导出权限、渗透测试。
- 未做并发 GUI 点击/权限撤销矩阵。

## 4. 结论

独立 Mimosa：0 findings。Hook：`NOT_VERIFIED`。不宣称项目绝对安全。
