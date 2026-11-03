# 打包卫生报告（V1.0）

- 日期：2026-11-03
- 结论：打包改为全新 staging；`dist/Billing` 全程未触碰；卫生门禁实测拦截过一次违规并已修复。

---

## 1. 变更

`tools/package/package.bat` 重写：

| 旧行为（缺陷） | 新行为 |
| --- | --- |
| 输出并覆盖 `dist\Billing` | 输出到 `target\package-staging\Billing`；**dist 全程不触碰** |
| 把旧 dist 的 data/backup/config/export/logs 移到 `_keep` 再搬回新包 | 完全删除该逻辑；全新 staging，无任何旧数据 |
| 无卫生检查 | 第 7 步门禁：七个数据目录必须为空；全包禁 `.db/.db-wal/.db-shm/.csv/.xlsx/.log/.gz`；任一命中即构建失败 |
| 候选可能携带真实账本 | 候选只含 Billing.exe、app、runtime 与七个空目录 |

输出提示明确标注：formal dist 未改变、可能含真实账本、数据在每用户
`%LOCALAPPDATA%\Billing\data`。

## 2. 实测

1. 首次运行：卫生门禁**真实拦截**——`runtime\legal\java.logging` 被通配
   `*.log` 误报，构建失败退出（门禁有效性的直接证据）；
2. 修复为精确扩展名匹配（`dir /s /b /a-d` + `%%~xF`）；
3. 复跑通过，产出干净候选。

候选核验（`target\package-staging\Billing`）：

| 项 | 结果 |
| --- | --- |
| data/backup/export/logs/temp/config/metadata | 7 个目录全部为空 |
| 禁止扩展名扫描 | 0 命中 |
| 运行时 JAR | 33（原 31 + jna + jna-platform）；无 junit/opentest4j/apiguardian |
| Billing.exe | `0bb30c47…efeaf91` |
| app/billing.jar | `e136fe85…c28a7` |
| dist/Billing | 未修改（仍为 Phase 4 原状，含真实数据） |

## 3. 干净候选冒烟（关键全链证据）

把候选复制到**共享可写 `%TEMP%`**（正是审计发现的攻击位置），`LOCALAPPDATA`
指向私有测试根，冒烟 4 秒自动退出：

- 退出码 0；`error.log` 0 字节；正常关闭日志齐全；
- 程序目录内 **0** 个 db/WAL/SHM/log/app.properties；
- DB、启动自动备份、三份日志、`app.properties`、JNA 本地库全部落在
  `<测试LOCALAPPDATA>\Billing\`。

证明：程序被放到任何可写共享目录，数据也不会再跟随程序目录。

## 4. 残余事项

- 候选未签名（延续既有限制）；正式发行仍需用户单独批准，本轮不打 Tag、不 push、
  不覆盖 dist。
- `docs/PACKAGING.md` 等文档仍描述旧 `dist` 流程，随正式发布文档一并更新（本轮
  以本报告为准）。
