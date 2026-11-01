# BILLING V2.0 — PHASE 5 最终完成报告

> 日期：2026-11-01
> 分支：`phase5-professional-reports`
> 最终代码/候选 HEAD：`26b67ce8eb9a6482fc0e8f9ba3b2059635f04697`
> 最终候选：`%TEMP%\Billing-2.1.0-Final-Candidate\Billing`
> 版本：2.1.0
> 数据库：Schema V2（20 表 / 34 索引 / 8 触发器 / 2 视图）
> **最终状态：B**
> 正式 `dist/Billing` 未替换；`billing-phase5-final` 未创建；未 push。

---

## 1. 基线

| 项 | 值 |
| --- | --- |
| 开工 HEAD | `47821fff8c49d2c1e1e675287cbd54e00f336777` |
| Phase 4 最终标签 | `billing-phase4-final` → `488713a66df6e619b7a96385ed75ebd6d4eab161`（未动） |
| Phase 4 旧标签 | `billing-phase4-complete` → `92f4f0d`（未动） |
| 正式 dist JAR | `a10e6148…`（未替换） |
| 正式 dist EXE | `91278cf4…`（未替换） |
| 正式 dist CFG | `dc792320…`（未替换） |
| 最终候选 HEAD | `26b67ce8eb9a6482fc0e8f9ba3b2059635f04697` |
| JDK | 21.0.11 |
| Maven | 3.9.9 |

---

## 2. H0–H8 状态

| 工作包 | 状态 | 关键证据 |
| --- | --- | --- |
| H0 基线/缺口 | 完成 | `PHASE5_REMAINING_GAP_REGISTER.md` |
| H1 历史导入修复 | PASS | 4 项测试；只读诊断/dry-run/备份/事务/审计/幂等；未对真实账本 apply |
| H2 报表结构 | PASS | 固定/弹性、储蓄率、时间分布、预算归因、periodComplete；3 项测试 |
| H3 导出/打印 | PARTIAL | 授权明细 Sheet、多页 A4、页码/页眉页脚、续页表头、预览；PDF 驱动级未自动验证 |
| H4 性能/懒加载 | PASS（有残余） | 1K/10K/100K 矩阵；100K 冷 summary 139ms；按页签懒加载；缓存键含身份/权限/版本 |
| H5 视觉矩阵 | PASS（失败态 PARTIAL） | 89 张真实 Stage 截图；3 尺寸 × 2 主题 × 2 缩放 × 7 页签 + 空/访客/未登录 |
| H6 候选业务 | PARTIAL | 候选 JAR 33/33；真实窗口登录页/关闭；完整 33 步 GUI 点击流未自动化 |
| H7 安全/回归 | PASS（T12/Mimosa 残余） | 950/0/0/2；独立克隆 950/0/0/2；109 安全用例 |
| H8 最终候选 | 完成 | 本报告 + 候选目录 BUILD_INFO/SHA256SUMS |

---

## 3. 最终测试

### 3.1 当前工作区

```text
mvn -B clean verify
Tests run: 950, Failures: 0, Errors: 0, Skipped: 2
BUILD SUCCESS
```

- Surefire XML：105 个 `TEST-*.xml`
- 跳过 2 项：
  - T12 内部符号链接
  - T12 外部符号链接
- 未提权、未开启 Developer Mode。

### 3.2 独立克隆

- 克隆 HEAD：`5e4fb8d`（H7 修复后；之后仅打包脚本 1 行与文档变化）
- `mvn -B clean verify`：950 / 0 / 0 / 2，BUILD SUCCESS
- 105 个 Surefire XML。

### 3.3 安全

- 11 个安全测试类，109 个用例全部通过；
- 覆盖 ADMIN/MEMBER/GUEST、三种可见性、私密数据、授权/撤销、角色降级、会话撤销、竞态；
- H6 候选 JAR 额外验证“管理员不可见 → 授权可见 → 撤销不可见”。

### 3.4 性能

100,000 笔隔离数据：

| 操作 | 中位数 | P95 |
| --- | ---: | ---: |
| summary（冷启动 139ms） | 134 ms | 143 ms |
| category | 139 ms | 144 ms |
| member | 146 ms | 152 ms |
| structural | 767 ms | 790 ms |
| accounts | 671 ms | 673 ms |
| annual | 1,195 ms | 1,221 ms |

- 1K/10K/100K 均有可重复矩阵、CPU/GC/堆记录；
- 首屏只装载 summary；其他页签按需；
- SQL 运行期计数/FX 帧时间未测。

---

## 4. 最终候选包

```text
%TEMP%\Billing-2.1.0-Final-Candidate\
├── Billing\                 (185 files + BUILD_INFO.txt + SHA256SUMS.txt)
└── build-final.log
```

| 项 | 值 |
| --- | --- |
| 文件数 | 187 |
| SHA256SUMS 条目 | 186（不含自身） |
| SHA 校验 | `sha256sum -c` 全部 OK |
| 体积 | 94 MB |
| 运行 JAR | 32（billing.jar + 31 依赖） |
| 测试依赖 | 0（无 junit/opentest4j/apiguardian） |
| 版本 | Manifest / `billing-version.properties` = 2.1.0 |
| EXE SHA-256 | `0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91` |
| JAR SHA-256 | `c2c0b1ff6adc25339ca8d6cdbcd900360988aa244ccc724f8f7d6dac69705d9e` |
| CFG SHA-256 | `b8e92744866521f27801db0c50d1c657c672b9f422bfa94cfb34b12cac973c36` |
| 签名 | **NotSigned（未伪造）** |

### 4.1 最终候选冒烟

在候选副本 `%TEMP%\Billing-2.1.0-Final-Smoke` 上运行，不修改最终候选：

- `Billing.exe` 真实窗口标题：`家庭成员登录`；
- 日志包含 `Billing 2.1.0` 与 `schema v2`；
- `logs/error.log` **0 字节**；
- 正常关闭；
- CLI `check --full`：20/34/8/2、结构指纹一致、数据体检通过、EXIT 0；
- 截图：[final-candidate-launch.png](../../screenshots/final-candidate-launch.png)。

---

## 5. 视觉验收

- 89 张 PNG，`docs/screenshots/phase5-final-hardening/`；
- `_failures.txt`：无渲染异常；
- 3 尺寸 × 2 主题 × 2 缩放 × 7 页签；
- 空账本、访客、未登录；
- 大金额、长账户名、固定/弹性支出；
- 修复了 150% 工具栏/金额列裁切、页签裁切、空态显示 0、未登录空白卡片。
- 失败/NO_PERMISSION 视觉态未强制截图；见 H5 文档。

---

## 6. 明确残余

| 残余 | 影响 | 是否阻断 B |
| --- | --- | --- |
| PDF 未做驱动级自动断言 | 只能按人工步骤验证 Print to PDF | 否，但阻断 A |
| H6 完整 33 步 GUI 点击流未自动化 | 候选窗口只验证启动/登录页/关闭；业务链用候选 JAR 覆盖 | 是（A） |
| H5 失败/NO_PERMISSION 视觉态缺失 | 视觉矩阵不完整 | 是（A） |
| T12-A/T12-B NOT TESTED | Windows 符号链接权限 | 是（A） |
| Mimosa partial/inconclusive | 不能声明安全认证通过 | 是（A） |
| 账户流/结构/年度 >500ms | 100K 大账本仍有等待 | 否 |
| 正式 dist/tag/push 未授权 | 未正式发布 | 否（B 候选） |

---

## 7. A/B/C 判定

### 为什么是 B

- H1/H2/H4/H7 有可复核实现与测试；
- H3 多页分页/明细 Sheet/预览已真实渲染并测试；
- H5 有 89 张真实 Stage 截图；
- H6 候选 JAR 33/33 与真实窗口冒烟通过；
- 最终候选从最终代码 HEAD 构建，SHA 校验、版本、运行期依赖、启动/关闭、CLI 体检均通过。

### 为什么不是 A

- PDF 未做驱动级验证；
- H6 未完成 33 步真实 GUI 点击；
- H5 失败/无权限视觉态未闭环；
- T12 NOT TESTED，Mimosa 仍 partial；
- 正式发行（dist/tag/push）未获授权。

### 为什么不是 C

- 核心报表、导出、打印分页、历史修复、性能与安全回归均有真实证据；
- 候选包可启动、可体检、可关闭；
- 残余已明确，不是“只能运行但不可用”。

## 8. 结论

**B。** 可作为 **Billing 2.1.0 最终候选包**提交用户评审；不能写成“Phase 5 全部完成/正式发布”，也不能把 PARTIAL/NOT TESTED 写成 PASS。

正式替换 `dist/Billing`、创建 `billing-phase5-final`、push，仍需用户明确授权。
