# PHASE 5 验收报告（H8 最终）

> **历史阶段报告：** 最终质量门禁结论、修复与候选以 `PHASE5_FINAL_QUALITY_GATE_REPORT.md` 为准；本文件保留为中期记录。

> 日期：2026-11-01
> 分支：`phase5-professional-reports`
> 结论：**B — 专业报表功能已可用、候选包可交付评审；存在明确残余，不宣布 A。**
> 正式 dist 未替换；正式 tag 未创建；未 push。

## 1. 工作包

| 工作包 | 状态 | 证据 |
| --- | --- | --- |
| H0 基线/缺口 | 完成 | `PHASE5_REMAINING_GAP_REGISTER.md` |
| H1 历史导入修复 | PASS | 4 项测试；`PHASE5_HISTORICAL_IMPORT_REPAIR.md` |
| H2 报表结构 | PASS | 固定/弹性、储蓄率、时间分布、预算归因、periodComplete；3 项测试 |
| H3 导出/打印 | PARTIAL | 明细 Sheet、多页 A4、页码/页眉页脚/续页表头、预览已测；PDF 驱动级未自动验证 |
| H4 性能 | PASS（有残余） | 1K/10K/100K 矩阵；100K 冷 summary 139ms；懒加载/缓存 |
| H5 视觉 | PASS（失败态 PARTIAL） | 89 张真实 Stage 截图；`PHASE5_VISUAL_ACCEPTANCE.md` |
| H6 候选业务 | PARTIAL | 候选 JAR 33/33；真实窗口登录页/关闭；完整 GUI 33 步未自动化 |
| H7 安全/回归 | PASS（T12/Mimosa 残余） | 950/0/0/2；克隆 950/0/0/2；109 安全用例 |
| H8 最终候选 | 完成 | 见最终报告与候选目录 |

## 2. 测试

- 当前工作区：`mvn -B clean verify` → **952 / 0 / 0 / 2**，BUILD SUCCESS。
- Surefire XML：105 个；跳过 2 项均为 T12 符号链接，NOT TESTED。
- 独立克隆 `03942d0`：952 / 0 / 0 / 2，BUILD SUCCESS。
- 安全包：11 类 109 用例全通过。
- 性能：100K 冷启动 summary 139ms；summary 中位数 134ms；structural 767ms；accounts 671ms；annual 1,195ms。

## 3. 候选包

- 路径：`%TEMP%\Billing-2.1.0-Final-Candidate\`
- 版本：2.1.0；Schema V2；运行期 32 JAR；无测试依赖；EXE NotSigned。
- 具体文件数/哈希/构建 HEAD 见 `BILLING_V2_PHASE5_FINAL_COMPLETION_REPORT.md` 与候选目录 `BUILD_INFO.txt` / `SHA256SUMS.txt`。

## 4. 残余（阻断 A，不阻断 B 候选评审）

1. PDF 已生成 6 页系统 PDF 并验证页眉/页脚/续页表头；单页来自多页作业第 1 页。
2. H6 完整 33 步 GUI 点击流未自动化；候选窗口只验证启动/登录页/关闭。
3. H5 失败/NO_PERMISSION 视觉态未截图；Visitors 仅覆盖 guest/未登录。
4. T12-A/T12-B NOT TESTED（Windows 符号链接权限）。
5. Mimosa partial/inconclusive；未声明安全认证通过。
6. 正式 dist 替换、正式 tag、push 未授权，未执行。
7. 账户流/结构/年度仍有 >500ms 操作；100K UI 真实交互未逐帧测量。

## 5. 结论

**B。** 不是 C：核心报表、导出、打印分页、性能、安全回归与候选包均有可复核证据。不是 A：PDF、完整 GUI 验收、T12/Mimosa 与正式发行授权未闭环。
