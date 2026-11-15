# 依赖许可证与供应链审计报告（G0V2-18，V3.4.1）

- 日期：2026-11-15
- 工具：`tools/security/LicenseAudit.mjs`（离线、可重复、失败关闭）
- 输入：`mvn -o dependency:list -DincludeScope=runtime`（32 项）、本机 Maven 仓库、便携候选 ZIP、`src/main/resources`
- 产物：`build/license-audit.json`、`THIRD_PARTY_NOTICES.md`（128 KB，随 ZIP 分发）、本报告
- 结论：**依赖面 32/32 许可可解析且无禁止性许可；分发运行时供应方与素材来源为 `REVIEW_REQUIRED`，需所有者决定（Q6/Q7）**

## 1. 方法与失败关闭

1. 解析 Maven 运行时依赖清单（含 JavaFX `win` 分类器），逐项定位本机 `.m2` JAR；
2. 沿 POM `<parent>` 链（≤8 层）解析 `<licenses>`，并读取 JAR 内 `META-INF/LICENSE|NOTICE|COPYING` 实体与
   Manifest 的 `Bundle-License/License-Name`；
3. 许可归一化到固定集合：Apache-2.0 / MIT / BSD-2|3-Clause / EPL-2.0 / LGPL-2.1 / GPLv2+CE；
   禁止集合：AGPL/SSPL/GPL-3.0（无 Classpath 例外）/Commons Clause/非商业许可；
4. 未知或缺失 → `REVIEW_REQUIRED`；禁止集合 → `POLICY_BLOCK`（exit 2）；
   工具缺失/JSON/清单异常 → exit 1；`--strict` 下存在 review 项 → exit 3；
5. 审计 ZIP 内 `app/lib` JAR 与依赖清单集合（多余/缺失均告警），读取 ZIP 内 `runtime/release`；
6. 读取运行时 `release` 与 `java.exe` 版本资源识别供应方；扫描素材文件并核对 `ASSET_PROVENANCE.md` 的 `STATUS:`。

## 2. 依赖许可结果（32/32）

- 许可分布：Apache-2.0 ×18、GPLv2+CE ×8（JavaFX）、LGPL-2.1/Apache-2.0 双许可 ×2（JNA）、
  EPL-2.0/LGPL-2.1 双许可 ×2（Logback）、MIT ×1（slf4j-api）、BSD-3-Clause ×1（curvesapi）。
- 无 `POLICY_BLOCK`；无缺失 JAR；所有组件均能定位到 POM 链声明或 JAR 内许可实体。
- 完整清单与许可文本见 `THIRD_PARTY_NOTICES.md` 附录（按内容哈希去重，含 Apache NOTICE 原文）。

| # | 依赖坐标 | 声明来源 | 解析许可 | 状态 |
|---|---|---|---|---|
| 1 | org.openjfx:javafx-controls:21.0.12 | 自身 POM → openjfx:javafx 父 POM | GPL-2.0-with-classpath-exception | OK |
| 2 | org.openjfx:javafx-controls:21.0.12:win | 同上 | GPL-2.0-with-classpath-exception | OK |
| 3 | org.openjfx:javafx-graphics:21.0.12 | 同上 | GPL-2.0-with-classpath-exception | OK |
| 4 | org.openjfx:javafx-graphics:21.0.12:win | 同上 | GPL-2.0-with-classpath-exception | OK |
| 5 | org.openjfx:javafx-base:21.0.12 | 同上 | GPL-2.0-with-classpath-exception | OK |
| 6 | org.openjfx:javafx-base:21.0.12:win | 同上 | GPL-2.0-with-classpath-exception | OK |
| 7 | org.openjfx:javafx-fxml:21.0.12 | 同上 | GPL-2.0-with-classpath-exception | OK |
| 8 | org.openjfx:javafx-fxml:21.0.12:win | 同上 | GPL-2.0-with-classpath-exception | OK |
| 9 | org.xerial:sqlite-jdbc:3.53.4.0 | POM + JAR LICENSE/LICENSE.zentus | Apache-2.0 | OK |
| 10 | net.java.dev.jna:jna-platform:5.17.0 | POM（双许可）+ JAR LICENSE | LGPL-2.1 / Apache-2.0 | OK |
| 11 | net.java.dev.jna:jna:5.17.0 | 同上 | LGPL-2.1 / Apache-2.0 | OK |
| 12 | com.fasterxml.jackson.core:jackson-databind:2.18.11 | POM + JAR LICENSE/NOTICE | Apache-2.0 | OK |
| 13 | com.fasterxml.jackson.core:jackson-annotations:2.18.11 | 同上 | Apache-2.0 | OK |
| 14 | com.fasterxml.jackson.core:jackson-core:2.18.11 | 同上 | Apache-2.0 | OK |
| 15 | com.fasterxml.jackson.datatype:jackson-datatype-jsr310:2.18.11 | 父链 → jackson-base | Apache-2.0 | OK |
| 16 | org.apache.poi:poi-ooxml:5.4.1 | POM + JAR LICENSE/NOTICE | Apache-2.0 | OK |
| 17 | org.apache.poi:poi:5.4.1 | 同上 | Apache-2.0 | OK |
| 18 | org.apache.commons:commons-math3:3.6.1 | 父链 → apache:16 | Apache-2.0 | OK |
| 19 | com.zaxxer:SparseBitSet:1.3 | POM | Apache-2.0 | OK |
| 20 | org.apache.poi:poi-ooxml-lite:5.4.1 | POM + JAR LICENSE/NOTICE | Apache-2.0 | OK |
| 21 | org.apache.xmlbeans:xmlbeans:5.3.0 | POM + JAR LICENSE.txt/NOTICE.txt | Apache-2.0 | OK |
| 22 | commons-io:commons-io:2.18.0 | 父链 → apache:33 | Apache-2.0 | OK |
| 23 | com.github.virtuald:curvesapi:1.08 | POM（BSD 3-Clause） | BSD-3-Clause | OK |
| 24 | org.apache.logging.log4j:log4j-api:2.25.5 | POM + JAR LICENSE/NOTICE | Apache-2.0 | OK |
| 25 | org.apache.commons:commons-collections4:4.4 | 父链 | Apache-2.0 | OK |
| 26 | org.apache.commons:commons-compress:1.27.1 | 父链 | Apache-2.0 | OK |
| 27 | commons-codec:commons-codec:1.17.1 | 父链 | Apache-2.0 | OK |
| 28 | org.apache.commons:commons-lang3:3.18.0 | 父链 | Apache-2.0 | OK |
| 29 | org.slf4j:slf4j-api:2.0.16 | 父链 → slf4j-bom | MIT | OK |
| 30 | org.apache.logging.log4j:log4j-to-slf4j:2.25.5 | POM + JAR LICENSE/NOTICE | Apache-2.0 | OK |
| 31 | ch.qos.logback:logback-classic:1.5.34 | 父链 → logback-parent（双许可） | EPL-2.0 / LGPL-2.1 | OK |
| 32 | ch.qos.logback:logback-core:1.5.34 | 同上 | EPL-2.0 / LGPL-2.1 | OK |

## 3. 内嵌运行时（REVIEW_REQUIRED）

| 事实 | 值 |
|---|---|
| 运行时版本 | 21.0.11（`runtime/release`） |
| 供应方 | **Oracle Corporation**（`runtime/bin/java.exe` VersionInfo；JAVA_HOME=`C:\Program Files\Java\jdk-21.0.11`） |
| 模块 | java.base/datatype/xml/prefs/desktop/logging/management/security.sasl/naming/scripting/transaction.xa/sql + jdk.crypto.ec/jdk.unsupported |
| 现状 | 便携候选 `BillingRC-2.1.0-portable.zip` 内嵌该 Oracle JDK 运行时 |

- 风险：Oracle JDK 21 的免费使用条款（NFTC）不等于 GPLv2+CE；**将 Oracle JDK 运行时随产品 ZIP 再分发**
  需要遵循 Oracle 的再分发条款。OpenJDK 构建（Temurin/Azul/Microsoft 等）采用 GPLv2+CE，再分发路径明确。
- 本机不存在 GPLv2+CE 的 JDK（`C:\Program Files\Java` 仅 Oracle jdk-17/21，`D:\java` 为 Oracle 8），
  因此**无法在当前环境内自主完成换源重建**；未下载/替换任何工具链。
- 可选处置（用户 Q6）：
  a) 允许下载 Eclipse Temurin 21（GPLv2+CE）并重建 app-image/ZIP，重新做便携验收（推荐，许可路径最清晰）；
  b) 书面确认本产品仅个人/家庭使用且接受 Oracle 条款，保留现有运行时并在发行说明中附 Oracle 条款；
  c) 不内嵌运行时、要求目标机自备 JDK（改变便携定位，不推荐）。

## 4. 发行候选内容（ZIP，已按新打包规则重建）

- `app/lib` JAR 数 **32/32**，与运行时依赖清单完全一致：无非清单 JAR、无缺失 JAR；
- ZIP 内 `runtime/release` 版本 21.0.11（与上节同一 Oracle 运行时）；
- `billing.jar` 由当前源码构建（应用源码自 `1291d45` 后未变；本轮仅工具/文档变更）；
- 2026-11-15 22:50 按新规则重建候选：`entries=187`（新增 `BillingRC\THIRD_PARTY_NOTICES.md`），
  `sha256=93f6d7841bde545c03c031a0dfd315658dc5883614c4ca6d03057443aa12fd63`；
- 连续两次构建 SHA-256 完全一致（可重现构建约束保持）；
- `Test-RcPortableAcceptance.ps1`：**`result=PORTABLE_DEPLOYMENT_VERIFIED`**（双部署隔离、替换/备份/导出/
  损坏恢复/data.dir 越界 exit 5、真实账本元数据未变）；证据见 `evidence/g0v2-18/portable-rebuild/`。

## 5. 素材与字体

- 图片 13 个 PNG（`src/main/resources/images/dashboard/**`），无 PNG 元数据、无第三方署名线索；
- 字体 0 个（无 ttf/otf/woff/woff2 捆绑；CSS 仅引用系统字体族，不构成再分发）；
- `ASSET_PROVENANCE.md` 已登记逐文件 SHA-256，`STATUS: UNCONFIRMED_PENDING_OWNER`；
  在所有者确认来源前，`LicenseAudit.mjs` 保持 `REVIEW_REQUIRED`（用户 Q7）。

## 6. 工具运行记录（本轮）

```text
LICENSE_AUDIT_RESULT=REVIEW_REQUIRED ok=32 review=0 block=0
LICENSE_RUNTIME REVIEW_REQUIRED vendor=Oracle Corporation version=21.0.11
LICENSE_ZIP OK jars=32 unexpected=0 missing=0
LICENSE_ASSETS REVIEW_REQUIRED files=13 provenance=UNCONFIRMED_PENDING_OWNER
```

原始 JSON：`build/license-audit.json`；声明文件：`THIRD_PARTY_NOTICES.md`。

## 7. 结论与状态

- **G0V2-18 = PARTIAL**：
  - 依赖许可清单/解析/禁止项判定/声明文件生成/打包接线/候选重建/双部署验收：**完成**
    （32/32 OK、0 禁止许可、notices 已随 ZIP、两次构建同哈希、PORTABLE_DEPLOYMENT_VERIFIED）；
  - 内嵌运行时供应方再分发合规：**REVIEW_REQUIRED（用户 Q6）**；
  - 素材来源确认：**REVIEW_REQUIRED（用户 Q7）**。
- 未删除/替换任何已批准依赖；未联网下载工具链；未改动 Schema 与业务代码。
- B1 / FORMAL_ACCESS / GATE0 状态不变：`PENDING_USER_DECISION` / `DISABLED` / `NOT_APPROVED`。
