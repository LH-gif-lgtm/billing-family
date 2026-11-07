# R5_SYMBOLIC_LINK_TEST_REPORT

- 结论：**当前环境无法创建符号链接；两项 JUnit 测试仍跳过；标记 NOT_VERIFIED**

## 1. 实际尝试

```text
Python os.symlink(target/r5-rehearsal/tmp/real.txt, link.txt)
OSError [WinError 1314] 客户端没有所需的特权
```

当前用户 `DESKTOP-NCVDQNT\L.L` 无 SeCreateSymbolicLinkPrivilege（或未启用开发者模式）。

## 2. 现有测试

`BackupPathMigrationReconciliationTest`：

- `t12ExternalSymbolicLinkWithMatchingShaIsRejected`
- `t12InternalSymbolicLinkWithMatchingShaIsRejected`

两项依赖 `createSymbolicLinkOrSkip`，当前环境仍跳过。  
未修改测试、未删除断言、未改成“无条件跳过”。

## 3. 未验证

- 内部/外部符号链接拒绝
- 链接目标替换
- 链接链
- 指向受保护账本的链接
- 路径规范化/恢复目标/备份目标
- junction/重解析点

## 4. 结论

```text
符号链接安全门禁：NOT_VERIFIED
测试未被篡改：PASS
生产 Windows 验收：BLOCKED
```

需在启用符号链接权限的独立测试用户/虚拟机重跑，不能通过修改测试来“通过”。
