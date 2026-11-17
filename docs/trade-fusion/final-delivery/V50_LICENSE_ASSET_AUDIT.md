# V5.0 许可证、运行时与素材来源审计

- 日期：2026-11-17
- 候选 ZIP：`BillingRC-2.1.0-portable.zip`（SHA-256 `21386f6b…`）
- 工具：`node tools/security/LicenseAudit.mjs`（真实读取 Maven 依赖、ZIP app/lib、候选运行时）
- 结果：**依赖 32/32 OK；运行时 OK；素材 REVIEW_REQUIRED；整体 REVIEW_REQUIRED（不阻断依赖合规，阻断素材最终确认）**

## 1. 依赖许可证（32 JAR，ZIP 内核对）

- `LICENSE_ZIP OK jars=32 unexpected=0 missing=0`；
- 逐项解析（示例）：JavaFX 21.0.12（GPL-2.0-with-classpath-exception）、sqlite-jdbc 3.53.4.0（Apache-2.0）、JNA 5.17.0（LGPL-2.1/Apache-2.0）、Jackson 2.18.11（Apache-2.0）、POI 5.4.1（Apache-2.0）、commons-math3/SparseBitSet（Apache-2.0）；
- 0 个禁止项、0 个未知依赖；`THIRD_PARTY_NOTICES.md` 已生成并打入 ZIP。

## 2. Java 运行时

| 项目 | 结果 |
|---|---|
| 来源 | Eclipse Adoptium Temurin 21.0.13+9（官方下载，SHA-256 校验） |
| 候选运行时 | `build/r12-rc/app-image/BillingRC/runtime/release` → `JAVA_VERSION=21.0.13` |
| 许可证 | GPLv2 + Classpath Exception（允许再分发） |
| 审计结果 | `LICENSE_RUNTIME OK vendor=Eclipse Adoptium version=21.0.13` |
| Oracle 运行时 | 未打入本候选；旧 `dist/Billing/runtime` 仅为历史目录，未参与本次审计结论 |

## 3. 素材（13 张 PNG）

- 文件：`src/main/resources/images/dashboard/**`，13 个 PNG，哈希清单见 `ASSET_PROVENANCE.md`；
- 元数据：PNG 内无作者/来源/版权字段；仓库无第三方署名线索；
- 字体/图标：未捆绑字体文件；未引入第三方图标库；
- 当前结论：**`ASSET_PROVENANCE = REVIEW_REQUIRED`（`UNCONFIRMED_PENDING_OWNER`）**；
- 关闭路径：仅项目所有者可确认“自产/委托设计且获再分发授权”或提供合法来源；工程不得自动标记 CONFIRMED。

## 4. 结论与发行影响

| 项目 | 状态 | 是否阻断发行 |
|---|---|---|
| Maven 依赖许可 | PASS（32/32） | 否 |
| Temurin 运行时许可/NOTICE | PASS | 否 |
| 第三方 NOTICE 打包 | PASS | 否 |
| 13 PNG 素材来源 | REVIEW_REQUIRED | **是**（最终发行前必须由所有者确认） |

不得以“依赖全绿”替代素材来源结论；不得伪造用户确认。
