# PHASE5 FINAL RELEASE CANDIDATE REPORT

> 日期：2026-11-02（RB 发行阻断清零轮）
> 版本：Billing 2.1.0
> 构建 HEAD：`267a545f28dd6830f4b49de20f14f125dd975b6b`
> 结论：**发行候选已生成并验证；未替换正式 dist、未创建 Phase 5 标签、未 push。**

## 1. 候选路径

```text
%TEMP%\Billing-2.1.0-Release-Blocker-Candidate-267a545\Billing
```

| 项 | 值 |
| --- | --- |
| 文件 | 187（含 BUILD_INFO、SHA256SUMS） |
| app JAR | 31（billing.jar + 30 运行依赖） |
| 体积 | 94 MB |
| 测试依赖 | 无 junit / opentest4j / apiguardian |
| 测试数据/日志 | data/logs 为空 |
| 运行时 | jlink 裁剪 runtime |
| 签名 | NotSigned（未伪造） |

## 2. 哈希

| 文件 | SHA-256 |
| --- | --- |
| `Billing.exe` | `0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91` |
| `app/billing.jar` | `e17d8560c15cae827b4579adce1320f2f1a55dd588ca8e55521a9f5df78d65eb` |
| `app/Billing.cfg` | `b8e92744866521f27801db0c50d1c657c672b9f422bfa94cfb34b12cac973c36` |

`SHA256SUMS.txt` 共 186 项；`sha256sum -c` 全部 OK。

## 3. 构建来源

- `git archive 267a545` → 临时源码目录；
- `tools\package\package.bat`：Maven package → 依赖复制 → jlink → jpackage app-image；
- 未使用旧 JAR、未手工替换 class、未使用未提交源码。

## 4. 冒烟

| 项 | 结果 |
| --- | --- |
| CLI `initdb` | schema v2 |
| CLI `check --full` | 20/34/8/2，结构指纹一致，EXIT 0 |
| `Billing.exe` | 真实窗口「家庭成员登录」 |
| `logs/error.log` | 0 字节 |
| 正常关闭 | 进程退出 |
| 数据位置 | 候选目录内 `data` |

截图：`docs/screenshots/phase5-final-quality/rb5-final-candidate-login.png`

## 5. 版本与测试

| 项 | 值 |
| --- | --- |
| 源码/Maven | 2.1.0 |
| JAR Manifest / version properties | 2.1.0 |
| EXE/CFG | 2.1.0 |
| Schema | V2（20/34/8/2） |
| 测试 | **960 / 0 / 0 / 2** |
| 独立克隆 | 960 / 0 / 0 / 2，BUILD SUCCESS |
| Surefire XML | 105 |
| 候选 HEAD | 267a545 |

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

该候选可作为正式发行审批输入；**不等于已批准正式发行**。
