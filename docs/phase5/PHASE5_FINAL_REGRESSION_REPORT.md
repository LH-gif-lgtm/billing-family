# PHASE5 FINAL REGRESSION REPORT（F6）

> **历史记录：** 本文对应 19a023a 的 957 项回归；RB 发行阻断清零轮已更新为 267a545 / 960 项，见 `PHASE5_RELEASE_BLOCKER_CLOSURE_REPORT.md`。

> 日期：2026-11-02
> 生产代码 HEAD：`19a023ab9c8787c0048eb61a98c607c0e442e7ee`
> 结论：**全量回归 PASS；独立克隆 PASS；最终候选从该 HEAD 重建。**

## 1. 全量回归

命令：

```text
mvn -B clean verify
```

结果：

| 项 | 值 |
| --- | ---: |
| 测试 | **957** |
| Failures | **0** |
| Errors | **0** |
| Skipped | **2** |
| Surefire XML | **105** |
| BUILD | **SUCCESS** |
| 用时 | 3 分 08 秒 |

Surefire XML 汇总与 Maven 汇总一致：957 / 0 / 0 / 2。

两个 skipped：

- T12-A 外部符号链接；
- T12-B 内部符号链接。

原因：Windows `SeCreateSymbolicLinkPrivilege` 限制；本轮未提权、未开 Developer Mode、未改注册表/安全策略。**仍为 NOT TESTED。**

## 2. 独立克隆

- 路径：`%TEMP%\billing-final-clone-19a023a`（`git clone` 源仓库，非工作区复制）
- HEAD：`19a023ab9c8787c0048eb61a98c607c0e442e7ee`
- 工作区：clean
- 命令：`mvn -B clean verify`
- 结果：**957 / 0 / 0 / 2，BUILD SUCCESS**
- 用时：3 分 10 秒

源仓库与克隆结果一致。

## 3. 本轮修复的回归保护

| 缺陷 | 回归测试 |
| --- | --- |
| 编辑账单在二次验证过期后保存才报错 | `TxnEditInteractionTest.editingAfterVerificationWindowPromptsForReverificationBeforeWrite` |
| 切换收入/支出后快捷分类不刷新 | `TxnUiViewModelTest.recentPicksFollowTheSelectedTransactionType` |
| 新增账户无可见范围、创建前不预检 | `AccountsPageTest.accountDialogDefaultsToPrivateAndOffersFamily` + 控制器预检 |
| 选中账单后「作废」仍禁用 | `TxnListInteractionTest.selectingNormalRowEnablesVoidAction` |
| 关键词搜索把无备注账单带入 | `TxnListInteractionTest.keywordSearchDoesNotIncludeNullRemarks` |

## 4. 安全检查回归

- 权限/隐私/会话/授权：既有安全测试全部通过；
- 报表授权、导出授权、账户资金流、预算、年度报表：通过；
- PDF 打印布局：通过（多页）；
- Schema V2：未变更；
- 导入权限/历史导入修复：通过。

## 5. 最终候选

| 项 | 值 |
| --- | --- |
| 构建来源 | `git archive 19a023a`，`tools\package\package.bat` |
| 路径 | `%TEMP%\Billing-2.1.0-Final-Quality-Candidate-19a023a\Billing` |
| 文件 | 187（186 项 SHA256SUMS） |
| app JAR | 31（billing.jar + 30 依赖） |
| 测试依赖 | 无 junit/opentest4j/apiguardian |
| 数据/日志残留 | 无 |
| EXE SHA-256 | `0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91` |
| JAR SHA-256 | `4b23cf5496bdfb11e85b0f39aee2f71d16cc24a6daa0091465a6c07366e7322a` |
| CFG SHA-256 | `b8e92744866521f27801db0c50d1c657c672b9f422bfa94cfb34b12cac973c36` |
| SHA 校验 | 全部 OK |
| 签名 | NotSigned（未伪造） |

隔离冒烟（最终候选的副本，不污染最终包）：

- CLI `initdb` + `check --full`：schema v2，20/34/8/2，结构指纹一致，EXIT 0；
- `Billing.exe` 真实窗口标题「家庭成员登录」；
- `logs/error.log` 0 字节；
- 正常关闭，进程退出。

## 6. 一致性

- 源码版本 2.1.0；
- JAR Manifest / `billing-version.properties` 2.1.0；
- EXE/CFG 版本 2.1.0；
- Schema V2；
- README/RELEASE_NOTES/SHA256SUMS 与候选一致（文档提交后更新最终 HEAD 记录）。

## 7. 结论

**F6 PASS（工程回归与候选重建）；T12 仍 NOT TESTED。** 正式 `dist`、Phase 5 标签、push 未执行。
