# PHASE5 FINAL RELEASE CANDIDATE REPORT

> 日期：2026-11-02
> 版本：Billing 2.1.0
> 构建 HEAD：`19a023ab9c8787c0048eb61a98c607c0e442e7ee`
> 结论：**最终质量候选已生成并验证；未替换正式 dist、未创建 Phase 5 标签、未 push。**

## 1. 候选路径

```text
%TEMP%\Billing-2.1.0-Final-Quality-Candidate-19a023a\Billing
```

| 项 | 值 |
| --- | --- |
| 文件 | 187（含 BUILD_INFO、SHA256SUMS） |
| app JAR | 31（billing.jar + 30 运行依赖） |
| 体积 | 94 MB |
| 测试依赖 | 无 junit / opentest4j / apiguardian |
| 测试数据/日志 | data/logs 为空；无临时 DB、无测试账本 |
| 运行时 | jlink 裁剪 runtime |
| 签名 | NotSigned（无证书，未伪造） |

## 2. 哈希

| 文件 | SHA-256 |
| --- | --- |
| `Billing.exe` | `0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91` |
| `app/billing.jar` | `4b23cf5496bdfb11e85b0f39aee2f71d16cc24a6daa0091465a6c07366e7322a` |
| `app/Billing.cfg` | `b8e92744866521f27801db0c50d1c657c672b9f422bfa94cfb34b12cac973c36` |

`SHA256SUMS.txt` 共 186 项；`sha256sum -c` 全部 OK。

## 3. 构建来源

- `git archive 19a023a` → 临时源码目录；
- `tools\package\package.bat`：Maven package → 依赖复制 → jlink → jpackage app-image；
- 未使用旧 JAR、未手工替换 class、未使用未提交源码；
- 构建后未对候选做任何手工替换。

## 4. 冒烟

在最终候选的独立副本上执行：

| 项 | 结果 |
| --- | --- |
| CLI `initdb` | schema v2，首建数据库 |
| CLI `check --full` | 20/34/8/2，结构指纹一致，EXIT 0 |
| `Billing.exe` | 真实窗口「家庭成员登录」 |
| `logs/error.log` | 0 字节 |
| 正常关闭 | 进程退出 |
| 数据位置 | 候选目录内 `data`，未使用真实 AppData 账本 |

截图：`docs/screenshots/phase5-final-quality/f6-final-candidate-login.png`

## 5. 版本一致性

| 项 | 值 |
| --- | --- |
| 源码/Maven | 2.1.0 |
| JAR Manifest | 2.1.0 |
| `billing-version.properties` | 2.1.0 |
| EXE/CFG | 2.1.0 |
| Schema | V2（20/34/8/2） |
| 测试 | 957 / 0 / 0 / 2 |
| 候选 HEAD | 19a023a |

## 6. 正式发行状态

| 动作 | 状态 |
| --- | --- |
| 替换 `dist/Billing` | 未执行 |
| 创建 `billing-phase5-final` | 未执行 |
| Git push | 未执行 |
| 删除历史候选 | 未执行 |
| 修改 Phase 4 标签 | 未执行 |
| 代码签名 | 未签名；未伪造 |

## 7. 结论

该候选可作为正式发行审批的输入；**不等于已批准正式发行**。正式替换 dist、打标签、push 仍需用户明确批准。
