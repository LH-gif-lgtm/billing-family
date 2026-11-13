# 依赖 CVE 交叉核对报告（OSV）

日期：2026-11-13  
扫描时间：2026-11-13 21:13（本地）  
数据源：`https://api.osv.dev/v1/querybatch`（公开漏洞库）  
输入：Maven 运行时依赖清单（`build/security-acceptance/20261113-211334/dependency-list.txt`）

## 1. 结论先行

```text
result=NO_KNOWN_VULNERABILITIES
packages=28 unique
noKnown=28
unknownPackages=0
vulnerabilityCount=0
```

**`NO_KNOWN_VULNERABILITIES` 只表示 OSV 当前未返回匹配公告，不表示不存在安全风险。**
实际可利用性仍需结合调用路径、版本、运行配置与人工评审；本轮未做自动升级。

## 2. 32 个依赖条目与 28 个唯一坐标的差异

依赖清单共 32 个条目，按 `group:artifact:version` 去重后 28 个唯一坐标。
差异全部来自 JavaFX 的平台分类器：

| 坐标 | 条目数 | 说明 |
|---|---|---|
| `org.openjfx:javafx-controls:21.0.12` | 2 | 无 classifier + `win` |
| `org.openjfx:javafx-graphics:21.0.12` | 2 | 无 classifier + `win` |
| `org.openjfx:javafx-base:21.0.12` | 2 | 无 classifier + `win` |
| `org.openjfx:javafx-fxml:21.0.12` | 2 | 无 classifier + `win` |

OSV 的 Maven 包坐标不含 classifier；同版本平台变体合并查询，因此 32 - 4 = 28。
这 28 个唯一坐标全部被查询，`unknownPackages=0`。

## 3. 实际扫描范围（28 个唯一坐标）

| 包 | 版本 | OSV 结果 |
|---|---|---|
| org.openjfx:javafx-controls | 21.0.12 | no known |
| org.openjfx:javafx-graphics | 21.0.12 | no known |
| org.openjfx:javafx-base | 21.0.12 | no known |
| org.openjfx:javafx-fxml | 21.0.12 | no known |
| org.xerial:sqlite-jdbc | 3.53.4.0 | no known |
| net.java.dev.jna:jna-platform | 5.17.0 | no known |
| net.java.dev.jna:jna | 5.17.0 | no known |
| com.fasterxml.jackson.core:jackson-databind | 2.18.11 | no known |
| com.fasterxml.jackson.core:jackson-annotations | 2.18.11 | no known |
| com.fasterxml.jackson.core:jackson-core | 2.18.11 | no known |
| com.fasterxml.jackson.datatype:jackson-datatype-jsr310 | 2.18.11 | no known |
| org.apache.poi:poi-ooxml | 5.4.1 | no known |
| org.apache.poi:poi | 5.4.1 | no known |
| org.apache.commons:commons-math3 | 3.6.1 | no known |
| com.zaxxer:SparseBitSet | 1.3 | no known |
| org.apache.poi:poi-ooxml-lite | 5.4.1 | no known |
| org.apache.xmlbeans:xmlbeans | 5.3.0 | no known |
| commons-io:commons-io | 2.18.0 | no known |
| com.github.virtuald:curvesapi | 1.08 | no known |
| org.apache.logging.log4j:log4j-api | 2.25.5 | no known |
| org.apache.commons:commons-collections4 | 4.4 | no known |
| org.apache.commons:commons-compress | 1.27.1 | no known |
| commons-codec:commons-codec | 1.17.1 | no known |
| org.apache.commons:commons-lang3 | 3.18.0 | no known |
| org.slf4j:slf4j-api | 2.0.16 | no known |
| org.apache.logging.log4j:log4j-to-slf4j | 2.25.5 | no known |
| ch.qos.logback:logback-classic | 1.5.34 | no known |
| ch.qos.logback:logback-core | 1.5.34 | no known |

## 4. 未覆盖/无法匹配

| 项 | 状态 |
|---|---|
| JavaFX classifier 平台变体 | 以同一 group:artifact:version 查询；classifier 差异未单独查询 |
| sqlite-jdbc/JNA/JavaFX 内含原生库 | OSV 按 Maven 包匹配，不审计 jar 内原生二进制 |
| 构建插件/父 POM/工具链 | 不在运行时依赖清单 |
| 集成模块 Jackcess 等非运行时依赖 | 不在本次运行时清单；RK-09 仍 OPEN |
| OSV 数据库时间戳 | API 响应未提供全局数据库更新时间；记录查询时间 2026-11-13 21:13 |
| 已知漏洞 | 本轮 0 条；无修复建议项 |

## 5. 可利用性与整改

- 本轮无 OSV 匹配公告，因此没有逐项 CVE 修复建议；不得据此宣称“无漏洞”。
- 若要升级依赖，先做使用路径评估与全量回归；不自动升级影响业务行为的依赖。
- 建议在联网 CI 增加 OSV 周期扫描，并用 OWASP Dependency-Check 交叉验证；
  CI 仅访问公开漏洞元数据，不上传源码/账本/成员/配置。
- 对 `sqlite-jdbc`/`jna`/JavaFX 的原生库，另行做供应链/二进制来源审计。
- Jackcess/集成模块依赖单独扫描，不能由运行时 OSV 结果覆盖。

## 6. 证据

- `evidence/security-refactor/20261113-211334/osv-dependency-check.json`
- 同目录 `dependency-list.txt`、`CONTROLS_SUMMARY.txt`
- 重新生成：

```powershell
mvn -o -B dependency:list -DincludeScope=runtime -DoutputFile=build/dependency-list.txt
node tools/security/OsvDependencyCheck.mjs --file build/dependency-list.txt
```
