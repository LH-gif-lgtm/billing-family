# BILLING V2.0 — FINAL PRODUCT TRUST & RELEASE CLOSURE V3.0

日期：2026-11-03
分支：`phase5-final-release-readiness`
最终代码提交：`909a2dc`
最终候选：`%TEMP%\Billing-2.1.0-Final-909a2dc\Billing`

## 1. 最终 Git HEAD

- 最终代码提交 `909a2dc`；本轮文档提交在其后，仅文档/证据。
- 工作区 clean；正式 `dist/Billing` 未覆盖；未创建 Phase 5 标签；未 push。

## 2. 最终代码提交

`909a2dc fix(ui): move external revision checks off the FX thread`

包含 R1 外部数据轮询、详情/打印重新鉴权、旧账本 UNKNOWN_OWNER 隔离、连接关闭测试。

## 3. 候选构建提交

候选从 `909a2dc` 构建；构建后验证 31/31 运行时 JAR，防止再次出现缺包候选。

## 4. 候选包完整性

- 位置：`%TEMP%\Billing-2.1.0-Final-909a2dc\Billing`
- `data/ backup/ export/ logs/ config/` 为空
- 无测试依赖、无真实账本、无源码
- `SHA256SUMS.txt` 186 条，全部 OK
- EXE 未签名

## 5. 基线测试变化

- 基线 970 tests / 0 / 0 / 2；R1/R3 后仍 970 / 0 / 0 / 2。
- 新增 `QueryConnectionFailureTest`（连接关闭 ERROR）。
- 未删除测试、未降低断言。

## 6. 新增测试

- `QueryConnectionFailureTest`：连接关闭 → ERROR、清空行。
- `TxnAuthorizationChainTest`：三身份授权、撤销、筛选、报表、CSV、压力。
- `LegacyAccessRepairServiceTest`：多成员 UNKNOWN_OWNER 隔离、事务回滚、幂等。

## 7. 独立克隆

克隆 `909a2dc`：970 / 0 / 0 / 2，BUILD SUCCESS。

## 8. R1 列表数据一致性

- 外部修改金额/备注、外部新增 FAMILY 账单、外部撤销 TXN 授权：均在 2 秒内反映到列表。
- 版本读取在后台线程，不阻塞 JavaFX；页面隐藏停止轮询；ERROR 不自动重试。
- 详情/打印有独立重新鉴权。
- 结果：**PASS（2 秒检测窗口，不宣称实时）**。

## 9. R2 异步取消

- 500K 账本年度报表：取消按钮可见且 enabled；点击后进入“已取消”，重试恢复年度报表。
- 20 次连续取消：仅 2/20 命中可交互窗口；其余查询先完成。
- 未测量线程/连接/GC 资源释放。
- 结果：**PASS（取消能力）/ PARTIAL（20 次稳定性）**。

## 10. R3 数据库故障

- 查询对象缺失：30/30 ERROR + 恢复。
- 连接关闭：ERROR + 清空。
- 损坏数据库：启动阻断 + 清晰提示 + 备份建议。
- 只读库读取 PASS；写失败明确 SQLITE_READONLY。
- 无效备份恢复被拒绝，原库体检通过。
- busy/超时/权限拒绝/恢复竞态：NOT TESTED。
- 结果：**PASS（可注入）/ PARTIAL（底层覆盖）**。

## 11. R4 33 步 GUI

- 本轮真实 PASS 13 / PARTIAL 3 / 历史未重跑 17。
- 未补做 17 项；不能写 33/33。
- 结果：**PARTIAL**。

## 12. R5 PDF

最终候选：

- 单页：1 页 A4，页脚 1/1，SHA `fd7668d2…5499`；
- 完整：6 页 A4，页脚 1/6…6/6，SHA `f6dd38a3…a507`。
- 空账本/长名称/深色/150%/取消/保存失败：NOT TESTED。
- 结果：**PASS（正常场景）/ PARTIAL（异常场景）**。

## 13. R6 Windows 环境

- 无 Windows Sandbox、VirtualBox、VMware、Hyper-V 管理权限、可登录干净用户。
- 最终候选受限 PATH + 无 JAVA_HOME + 中文/空格路径启动 PASS。
- 完整 22 步干净环境：**BLOCKED**。

## 14. R7 T12

- T12-A/T12-B 仍 SKIPPED（Windows 无法创建符号链接）。
- 未获得提权/特殊权限环境；没有把 SKIPPED 写成 PASS。
- 发行风险保留。

## 15. R8 安全与性能

- Mimosa deep scan：0 findings、依赖 0、completed、seal `sha256:c9038e2a…ca96`。
- 1K/10K/100K 性能矩阵沿用；100K summary 132ms、annual 1186ms、peak 658MB。
- 500K 年度报表可取消，但 20 次稳定性不足。

## 16. Mimosa

0 findings 不是安全认证；历史 inconclusive/partial 记录保留。

## 17. 候选 SHA

| 文件 | SHA-256 |
| --- | --- |
| `app/billing.jar` | `fff521697b0e8d0ed8a8153f0856bb24aac1d1a87e56d7c32fe666993569994d` |
| `Billing.exe` | `0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91` |
| `app/Billing.cfg` | `b8e92744866521f27801db0c50d1c657c672b9f422bfa94cfb34b12cac973c36` |

候选 JAR 与克隆 909a2dc：567 entries，0 binary/content diff，13 个 CRLF 文本差异；31 个运行时 JAR 哈希一致。

## 18. 未解决风险

- R6 干净环境 BLOCKED（发行门槛）。
- R4 17 项未本轮重跑。
- R2 20 次取消稳定性、R3 busy/超时/权限/恢复竞态、R5 PDF 异常场景未覆盖。
- 外部修改后列表有约 2 秒窗口；不是实时同步。
- EXE 未签名；仅 app-image。
- T12 符号链接测试 SKIPPED。

## 19. 最终评级

**B（仍需整改）。**

R1 已真正关闭；R2 取消能力可用但稳定性不足；R3 仅覆盖可注入故障；R4 未补齐；R6 BLOCKED。按规则不能升 A/A-。

## 20. 正式发行建议

**不建议现在正式发行。** 正式 dist、Phase 5 标签、push、签名、安装包均未执行，等待用户明确批准。
