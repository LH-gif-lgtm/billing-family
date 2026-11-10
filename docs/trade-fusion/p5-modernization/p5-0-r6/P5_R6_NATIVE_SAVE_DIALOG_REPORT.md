# R6-03：原生 Windows 保存框

**S01–S12 在列出的复现条件下通过。** S09 用真实文件发布失败验证，不假称已执行磁盘耗尽、部分 buffered write 或临时清理自身失败。最终独立 Maven 1/0/0/0，窗口用例 79.70 秒，2026-11-10 19:59:38 +08:00 完成。

实际 JavaFX 文件选择器；用 PID、窗口类、标题及弹窗所有者验证目标，通过 UI Automation/原生控件消息驱动；没有人工 OS 点击。真正按下的任务对话框动作采用 [Microsoft TDM_CLICK_BUTTON](https://learn.microsoft.com/en-us/windows/win32/controls/tdm-click-button)。截图只归档合成 Stage 和确定不含用户目录内容的原生提示。

| 项 | 实测结果 |
|---|---|
| S01 正常 | 合成 CSV 内容逐行核对；单仓导出另外确认数据范围 |
| S02 取消 | 未生成文件 |
| S03 空名 | 原生选择器保持打开；取消后无文件 |
| S04 非法名 | 真实校验提示；未产生目标 |
| S05 无效路径 | 真实校验提示；不存在的目标未被创建 |
| S06 不可写 | 隔离目录 NTFS ACL 禁新增，探针实际 AccessDenied；原生拒绝并明确拒绝可能的替代目录 |
| S07 同意覆盖 | 原生确认，目标完整替换为预期 CSV |
| S08 拒绝覆盖 | 原生拒绝，旧字节不变 |
| S09 IO 失败 | 真实 Windows 排他删除共享限制阻止发布；暂存确实创建，旧目标字节不变 |
| S10 清理 | WatchService 捕获暂存创建和删除；最终无临时文件 |
| S11 撤权 | 选择器打开时撤权；同一会话确认后无文件、无成功事件 |
| S12 审计 | 异常矩阵只有 S07 增加一个成功审计，其余失败未冒记成功 |

最终目录只包含五个合成 CSV：正常与覆盖文件各 347 B 且同 SHA-256 `97176e2337be3e784685b2c0f173ec990eb1ae769a20dde55af99884c4c00c57`；单仓 256 B；覆盖拒绝保留 18 B，发布失败保留 25 B。见[原生截图](evidence/native/)和[消息日志](evidence/native/native-actions.md)。

测试修改仍保留在工作区：真实项目的 vendor Hook 拦住测试启动器；未跳过门禁。详见 [Hook 报告](P5_R6_GIT_HOOK_REPORT.md)。

原生复测镜像与工作区 SHA-256 一致：`TradeGuiE2ETest.java` 为 `28bb1505f870004913b93d62c79979d818d1c0ab8265fcb04642f98b94cfdd48`，`native-save-picker.ps1` 为 `1cc1cbc8d6982b0f366fc60a9157b3bcca855379e872ecfccda08d322d99bf7`。
