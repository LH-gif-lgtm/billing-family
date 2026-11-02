# PHASE5 MIMOSA FINAL SCAN

> 日期：2026-11-02
> 项目：`C:\Users\L.L\Desktop\billing`
> 结论：**最终 diff 深度扫描 0 findings；扫描运行仍为 inconclusive/partial，不能声明安全认证。**

## 1. 最终扫描

| 项 | 值 |
| --- | --- |
| scanId | `scan-2026-11-02T02-05-01.935Z-4b9fae1f6b2d` |
| 深度 | deep |
| seal | `sha256:03cf0778e47dcdcb681bb616ee43bb265d3f756c2794a327cf565d9b95e08151` |
| findings | **0** |
| 依赖风险 | 0 个受影响包（completion=completed） |
| runStatus | `inconclusive` |
| completeness | `partial` |
| 覆盖缺口 | 部分分析阶段未完整覆盖；调用图部分不完整（动态派发/规模） |

## 2. 本轮处理的两个告警

### 2.1 SQL 注入（误报，但已改写）

Mimosa L2 对 `TxnRepository.java:274/277` 报“用户输入拼接 SQL”。实际代码：

- SQL 是字符串字面量；
- 所有用户值通过 `PreparedStatement` 的 `?` 绑定；
- 关键词通过 `JdbcSupport.likePattern()` 转义后绑定。

为消除扫描器对 `IFNULL(?, '%')` 的误判，已改为：

```sql
IFNULL(remark, '') LIKE ? ESCAPE '\'
```

无关键词时绑定 `%`；有关键词时绑定 `%keyword%`。仍是参数化查询，null remark 不再被误匹配。

### 2.2 path-traversal（验收工具）

`tools/ui-capture/postprocess.py` 原先直接使用 `sys.argv[1]` 作为截图目录。已增加：

1. 解析后的目录必须位于项目根目录内，否则退出；
2. 参考图改为固定的项目内路径，不再由命令行参数派生。

这是验收工具，不是产品代码；修改后 `C:/Windows` 输入会被拒绝。

## 3. 复扫结果

- 第一次复扫：SQL 告警消失，剩余 1 个 postprocess path-traversal；
- 第二次复扫：**0 findings**；
- 扫描仍 `inconclusive/partial`，因为威胁模型/发现阶段覆盖不完整，且调用图有动态派发缺口。

## 4. 结论

- 不把 0 findings 写成“安全认证通过”；
- 不把 inconclusive 写成“全部安全”；
- 本轮新增/修改行未留下扫描器可复现的高危 finding；
- T12 仍 NOT TESTED，正式发行仍需用户批准。
