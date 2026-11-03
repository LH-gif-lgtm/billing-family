# A0 — 独立审计基线

时间：2026-11-03 15:30–15:46（本地）
分支：`phase5-final-release-readiness`
HEAD：`b219c6c`
代码提交：`909a2dc`

## Git

- 工作区：clean，index 无暂存。
- 最近 20 次提交见 `git log -20`。
- `909a2dc..b219c6c` 实际差异只包含 README、docs、验收截图/证据；无 Java/FXML/CSS/pom/脚本/资源变化。
- 标签：仅 Phase 2/3/4 历史标签，无 Phase 5 正式标签。
- 无未完成 Git 操作。

## 候选

`%TEMP%\Billing-2.1.0-Final-909a2dc\Billing`

| 项目 | 实际 |
| --- | --- |
| 文件总数 | 187 |
| 大小 | 94 MB |
| app JAR | 31 |
| 测试依赖 | 无（无 JUnit/opentest4j/apiguardian） |
| data/backup/export/logs/config 文件 | 0 |
| `billing.jar` | `fff521697b0e8d0ed8a8153f0856bb24aac1d1a87e56d7c32fe666993569994d` |
| `Billing.exe` | `0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91` |
| `Billing.cfg` | `b8e92744866521f27801db0c50d1c657c672b9f422bfa94cfb34b12cac973c36` |
| SHA256SUMS | 186 条，`sha256sum -c` 全部 OK |

Manifest：`Main-Class: com.billing.Launcher`，`Implementation-Version: 2.1.0`。

## 正式 dist

`dist/Billing` 未覆盖，仍为 Phase 4：

- JAR `a10e614836ff4271b35b1d8e220648135338aec61e7fd7024330bdc51edc8f3b`
- EXE `91278cf485faa282b419a3a6664b1fd1a237b4578129c6870ec88ea6ae27c053`
- CFG `dc7923206e1fa33488ff1a50087c69df9a7329523a8eae1df5bc7d1a75beab2e`
- Manifest `Implementation-Version: 2.0.0-phase4-rc1`

## 测试基线与进程

- 108 个 Surefire XML；970 tests / 0 failures / 0 errors / 2 skipped。
- 无 Billing/java 进程残留。

## 异常

- 用户提供的文档 HEAD 为 `de166ed`；实际当前 HEAD 为 `b219c6c`（在其后新增用户手册/启动审计文档），代码提交仍为 `909a2dc`。
- 该差异为文档提交，不影响候选。

## 判定

A0 **PASS**。
