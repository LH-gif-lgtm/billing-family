# R4_D_ATTACHMENT_EXCEPTION_REPORT

- 清点：48 个 `.xls`/`.apt` 原始文件
- 业务凭证附件：**0**
- 可建立单据关联：**0**
- 结论：**附件关联 BLOCKED；48 个文件不是历史业务凭证附件，而是导入模板/示例与报表版式**

## 1. 分类

| 类型 | 数量 | 用途 | 是否业务附件 |
|---|---:|---|---|
| `.xls` | 34 | 供应商/客户/商品/期初库存/期初应收/期初应付等导入模板或示例 | NO |
| `.apt` | 14 | 采购/销售/库存/往来报表版式 | NO |
| 合计 | 48 | — | 0 |

- 34 个 Excel 中，空白模板 17 个、带示例行 17 个。
- 期初库存/应收/应付只有模板和示例，没有已填写的 25 实际期初。
- 14 个 APT 是报表版式，不是业务单据附件。
- 原始目录未发现 PNG/JPG/PDF 扫描件。

## 2. 数据库引用

```text
B_goods_picture       0 行
CRM_ClientFiles       0 行
B_ClientPicType       7 行（类型定义，不是文件）
无附件关联表
```

- 48 个文件均未在 `B_*` 表中找到路径、文件名或哈希引用。
- 没有可靠证据把任一文件关联到采购/销售/收款/付款单据。

## 3. 关联状态

| 状态 | 数量 |
|---|---:|
| NOT_A_BUSINESS_ATTACHMENT | 48 |
| EXACT_LINK | 0 |
| HIGH_CONFIDENCE | 0 |
| LOW_CONFIDENCE | 0 |
| UNLINKED | 0（因为不是业务附件） |
| CORRUPTED | 0 |
| MISSING | 0 |

## 4. 迁移测试

`R4_D_ATTACHMENT_MIGRATION_TEST.md`：

```text
48/48 复制后 SHA 一致
重复文件：DETECTED（同 SHA）
损坏文件：可检出（最后字节翻转）
回滚后重新复制：48/48
```

机制 PASS，但不能把“模板/版式复制成功”说成“历史凭证附件已迁移”。

## 5. 结论

```text
48 个文件：VERIFIED_HASH / READABLE
业务附件：0
单据关联：0
迁移机制：PASS
附件完整性：PARTIAL（没有实际凭证附件可验证）
```

如果经营者另有扫描件/照片/PDF，需提供原始目录；在提供前，附件关联保持 BLOCKED。
