# P4-R5 提交链

## 1. 起始基线

```text
a898520 test(p4-r5): verify transit source isolation rounding and reversal
c331b1a fix(p4-r5): preserve transfer source costs through shared transit warehouse
2bfa815 docs(p4-r5): record 1232-test foundation checkpoint and three open blockers
79302b1 test(p4-r5): cover access grants and inventory rollback invariants
62a65d0 fix(p4-r5): add inventory access foundation and guarded stock invariants
f1d7dc7 docs(p4): record R5 closure baseline and reproduced blockers
```

## 2. 本轮提交

```text
f40cd91 feat(p4-r5): complete inventory ledger, permissions and reconciliation
6212f87 test(p4-r5): add ledger, quality, performance and seven GUI E2E
495ab3b docs(p4-r5): record closure acceptance, security and evidence
242db5e fix(p4-r5): keep warehouse scope deny-by-default and push ledger pagination into SQL
c69cabe docs(p4-r5): re-audit deny-by-default permissions and SQL pagination
5d55300 docs(p4-r5): record final closure head
```

复核修复后的资产审计在代码/文档 HEAD `c69cabe` 重新生成；最后一条提交只保存该审计证据。最终 HEAD 以 `git rev-parse HEAD` 为准。

## 3. 边界

- 分支：`feature/trade-fusion-p4-r1-closure`
- 未 push 远程。
- 未 reset --hard、未 clean 用户未跟踪目录。
- 只提交本项目源码、测试、迁移、文档和证据。
- `billing-acceptance/`、`docs/merge-analysis/`、`docs/project-cleanup/` 未纳入。
