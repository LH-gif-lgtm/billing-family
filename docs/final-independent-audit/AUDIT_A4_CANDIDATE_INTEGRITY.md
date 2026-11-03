# A4 — 最终候选真实性与独立运行

时间：2026-11-03
结论：**候选完整性 PASS；独立启动 PASS；全新账本完整 15 步业务链 PARTIAL（未在本轮全部执行）。**

## 1. 候选完整性

| 项目 | 实际 |
| --- | --- |
| 路径 | `%TEMP%\Billing-2.1.0-Final-909a2dc\Billing` |
| 文件总数 | 187 |
| 大小 | 94 MB |
| app JAR | 31 |
| 测试依赖 | 无 |
| data/backup/export/logs/config 文件 | 0 |
| SHA256SUMS | 186 条，全部 OK |
| JAR | `fff521697b0e8d0ed8a8153f0856bb24aac1d1a87e56d7c32fe666993569994d` |
| EXE | `0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91` |
| CFG | `b8e92744866521f27801db0c50d1c657c672b9f422bfa94cfb34b12cac973c36` |

Manifest：`Main-Class: com.billing.Launcher`，版本 2.1.0。

无真实账本、测试数据库、备份、导出、日志、源码。

## 2. 与源码一致性

候选 JAR 与当前克隆 `b219c6c`（代码 `909a2dc`）构建的 JAR：

```
candidate_entries=567 clone_entries=567
missing=0 extra=0 binary_diff=0 content_diff=0
newline_only=13（CSS/FXML/pom 的 CRLF 差异）
```

31 个运行时 JAR 与 `target/app` 名称/SHA 完全一致（前序构建验证，本轮候选哈希未变）。

## 3. 独立启动

候选复制到：

```
C:\Users\L.L\AppData\Local\Temp\审计 独立运行\Billing
```

条件：

- `JAVA_HOME` 为空；
- `PATH=C:\Windows\System32;C:\Windows`；
- 中文+空格路径；
- 空 data 目录。

结果：登录窗口显示，835×617；截图 `evidence/A4_isolated_startup.png`。

## 4. 未执行

全新账本完整 15 步（首次设置 PIN、新增收入/支出、报表、CSV/XLSX、备份、重启、恢复）未在本轮全部执行。A5 使用预置 A1 账本完成了登录、授权、报表、导出、打印；A3 用 CLI 完成备份/恢复。不能把这些组合写成“A4 全新账本 15 步 PASS”。

## 5. 判定

候选完整性与独立启动 **PASS**；全新账本完整业务链 **PARTIAL**。
