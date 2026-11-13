# R12-06f MDB 读取依赖评审

日期：2026-11-13
范围：`p5-modern/billing-integration`（现代集成分支；**不进入**正式 `billing.jar` / RC app-image）

## 新增依赖

| 坐标 | 版本 | 许可证 | 用途 |
|---|---|---|---|
| `com.healthmarketscience.jackcess:jackcess` | 4.0.8 | Apache License 2.0 | 只读解析 Jet 3/4 MDB |
| `org.apache.commons:commons-lang3` | 3.18.0 | Apache License 2.0 | 覆盖 Jackcess 声明的 3.10，使用已有较新版本 |
| `commons-logging:commons-logging` | 1.3.6 | Apache License 2.0 | 覆盖 Jackcess 声明的 1.2 |

依赖树实测：

```text
+- com.healthmarketscience.jackcess:jackcess:jar:4.0.8:compile
+- org.apache.commons:commons-lang3:jar:3.18.0:compile
+- commons-logging:commons-logging:jar:1.3.6:compile
```

## 控制

- 只通过 `JackcessMdbReader` 使用；默认 `UnavailableMdbReader` 仍失败关闭，产品不会自动读取真实库。
- 以 `ReadOnlyMdbFiles.openReadOnly`（`FileChannel` READ）打开，拒绝符号链接；Jackcess 以
  `setChannel(...).setReadOnly(true)` 打开，禁止写入。
- 不联网、不解析链接表、不执行宏/查询；二进制/复杂列直接拒绝，避免静默截断。
- 集成模块不进入正式家庭应用或 RC 候选，新增依赖不改变正式发行包。

## 未完成的供应链检查

- 未运行 OWASP Dependency-Check/Snyk 等 CVE 扫描器；`Semgrep` 亦不可用。
- 因此本评审只记录许可证、版本与使用边界，**不能宣称无已知漏洞**。
- 后续发布前应补一次依赖漏洞扫描；该缺失不阻断隔离读取器测试，但阻断“安全验收已完成”的表述。

## 结论

依赖可接受用于隔离迁移预演（Apache-2.0、只读、非发行包）；真实小管家库兼容仍未验证。
