# R6-04：Git Hook 和 scanner_enobufs

**NOT_VERIFIED / 严格门禁 BLOCKED。** Git 门禁是真实执行的；尚不能替代原 ZCode 宿主的加密插件入口，也存在已经实测的漏检。没有删除 Hook、跳过验证或永久改变 Git 配置。

| 实验 | 实际结果 |
|---|---|
| 独立临时仓库，安全 Java | 真实 git commit 成功 |
| 独立临时仓库，直接拼接 SQL 后执行 | 真实 git commit 被拒，退出 1，2 个 HIGH，HEAD 不动 |
| 独立临时仓库，先赋给局部变量再传 prepareStatement | **危险负例实际提交成功**，vendor 门禁漏检 |
| 同一 vendor scanner 42 个压力文件，32 KiB 子进程缓冲 | 可控复现 ENOBUFS，status=null，输出截断；不证明历史宿主使用同一阈值 |
| 同一输入流式落盘 | 1,268,182 B 可解析 JSON，退出 2（发现 HIGH），2,352 条；证明可避免此处输出截断，不是宿主修复 |
| 实际项目，临时安装 vendor 严格 Hook 后显式绑定 | 通过安全工具提交 `6f615276fade506a200dd0a65281d2293d3aed6c`；只识别其中 1 个源文件 |
| 实际项目，尝试原生 GUI 测试提交 | Hook 拒绝：`TradeGuiE2ETest.java:L2641` 命令注入 HIGH；未重试绕开，两个测试文件留在工作区 |

被拒的进程调用是测试树内固定 `powershell.exe -File` 及独立参数项，不由业务输入或 shell 表达式拼装，目标是隔离测试目录；人工可达性判断不能代替 Hook 裁定，也不抵消 SQL 漏检。证据与操作见 `tools/trade/R6HookAudit.mjs`，不把生成的危险 Java 纳入项目。

后续需取得原宿主入口，在相同输入/规模下取原始返回码、流完整性与失败关闭行为，修正局部变量数据流并复测安全与危险真实提交。流式方案依据 [Node child_process 文档](https://nodejs.org/api/child_process.html)，不能将替代通道成功写成 `scanner_enobufs` 已修复。
