# Billing V2.0 阶段三 D：首页视觉定向修复复验报告

> 复验日期：2026-10-16
> 当前结论：**两个技术阻断项已解决；D 节点仍等待用户最终视觉确认**
> 范围：仅修复深色主题文字对比度与大字号关键信息截断；未进入阶段三 E/F，未进入第四阶段 B–F。

## 1. 基线与数据安全

- 分支：`phase3-ui-upgrade`
- 修复前 HEAD：`eb9b3b93f8c210f6bbe662a05bef2c772f5f7e63`
- 截图与测试全部使用 `target/` 下的临时 schema v2 账本。
- 有数据夹具为测试生成的 24 笔账单和 1 条预算；空数据夹具为 0 笔账单。
- 未打开、修改、备份或恢复真实用户账本；未修改数据库结构、迁移文件、财务算法或权限模型。
- 阶段四设计文档仍保留在既有提交中，本轮没有新增阶段四代码。

## 2. 本轮修复结果

### 2.1 深色主题文字对比度

已为以下插画叠加文字建立局部文字安全区和主题专用颜色：

- 顶部主标题与家庭信息；
- 月份卡年份、月份、标题和摘要；
- 离线状态说明及身份信息；
- 快速记账、刷新和主题按钮。

处理方式是局部高不透明度圆角底层，没有给整张天空、小屋、猫咪插画增加深色遮罩。浅色主题继续使用同一组件结构。`ColorContrastTest` 对明亮插画背景上的文字重新计算对比度并通过。

### 2.2 150% 大字号截断

已完成：

- 月份标题完整显示 `2026 年 10 月`；
- 四张财务卡金额完整显示，空间不足时优先隐藏符号和纯装饰插画；
- 月份卡和指标卡在大字号下增加必要高度；
- 图表标题允许换行，分类图长标题不再显示省略号；
- 快速记账和刷新按钮保持完整，不与相邻内容重叠；
- 内容区继续通过垂直滚动访问下方图表与明细。

自动化回归会读取 JavaFX 实际渲染文字节点，检查月份、四项金额和图表标题是否含省略号，并检查金额边界没有超出卡片。

## 3. JavaFX 实际截图

以下截图来自已显示的真实 JavaFX `Stage`，加载真实 FXML、Controller、Service、授权会话和临时 SQLite 账本；不是 FXML 静态预览，也不是生成图片。

| 状态 | 截图 |
|---|---|
| 有数据，浅色，1280×800 | [01-shell-dashboard-light.png](screenshots/phase3-final/after-fix/01-shell-dashboard-light.png) |
| 有数据，深色，1280×800 | [02-shell-dashboard-dark.png](screenshots/phase3-final/after-fix/02-shell-dashboard-dark.png) |
| 150% 字号，浅色，1280×800 | [04-shell-dashboard-150pct-light.png](screenshots/phase3-final/after-fix/04-shell-dashboard-150pct-light.png) |
| 有数据，浅色，1440×900 | [05-shell-dashboard-light-1440x900.png](screenshots/phase3-final/after-fix/05-shell-dashboard-light-1440x900.png) |
| 有数据，浅色，1586×992 | [06-shell-dashboard-light-1586x992.png](screenshots/phase3-final/after-fix/06-shell-dashboard-light-1586x992.png) |
| 有数据，深色，1586×992 | [07-shell-dashboard-dark-1586x992.png](screenshots/phase3-final/after-fix/07-shell-dashboard-dark-1586x992.png) |
| 深色复验，1280×960 | [08-shell-dashboard-dark-1280x960.png](screenshots/phase3-final/after-fix/08-shell-dashboard-dark-1280x960.png) |
| 150% 字号复验，1280×960 | [09-shell-dashboard-150pct-1280x960.png](screenshots/phase3-final/after-fix/09-shell-dashboard-150pct-1280x960.png) |
| 空账本，浅色，1280×800 | [10-shell-empty-light.png](screenshots/phase3-final/after-fix/10-shell-empty-light.png) |
| 空账本，浅色，1586×992 | [11-shell-empty-light-1586x992.png](screenshots/phase3-final/after-fix/11-shell-empty-light-1586x992.png) |

![深色主题复验](screenshots/phase3-final/after-fix/08-shell-dashboard-dark-1280x960.png)

![150% 大字号复验](screenshots/phase3-final/after-fix/09-shell-dashboard-150pct-1280x960.png)

## 4. 修复前后与参考图对照

- [深色主题修复前后](screenshots/phase3-final/after-fix/compare-dark-before-after.png)
- [150% 大字号修复前后](screenshots/phase3-final/after-fix/compare-large-font-before-after.png)
- [1586×992 原始参考图与当前 JavaFX 实现](screenshots/phase3-final/after-fix/compare-reference-current-1586x992.png)

![深色主题修复前后](screenshots/phase3-final/after-fix/compare-dark-before-after.png)

![大字号修复前后](screenshots/phase3-final/after-fix/compare-large-font-before-after.png)

## 5. 尺寸、DPI 与状态验证

| 验证项 | 结果 |
|---|---|
| 显示器物理分辨率 | 2560×1600 |
| Windows 缩放 | 150%，DPI 144 |
| JavaFX 1280×800 | 截图实际像素 1280×800，普通字号与 150% 字号均通过 |
| JavaFX 1440×900 | 截图实际像素 1440×900，通过 |
| JavaFX 1586×992 | 截图实际像素 1586×992，浅色与深色均通过 |
| 空账本 | 提醒、四项金额和两个图表空状态均为真实空数据 |
| 有数据账本 | 趋势、分类、预算与金额均来自临时账本服务 |
| 本地插画 | A01–A13 继续使用项目内 PNG，保持宽高比；未重新制作或联网加载 |

1280×800 在大字号下首屏不能同时容纳完整下半图表，但滚动条可用，关键信息没有被裁剪或替换为省略号。该行为符合“优先保证文字完整、必要时滚动”的验收规则。

## 6. 测试结果

### 6.1 UI 专项

命令：

```text
mvn -B "-Dtest=DesignSystemTest,ColorContrastTest,LayoutGeometryTest,SettingsAndThemeTest" test
```

结果：36 项，失败 0，错误 0，跳过 0，构建成功。

截图专项：`UiSnapshotTool#renderAllPages` 1 项通过，完成有数据、空数据、浅色、深色、多尺寸和 150% 字号的真实 JavaFX 截图。

### 6.2 完整回归

命令：

```text
mvn -B clean verify
```

首次执行发现新增安全区使用了不在设计刻度内的 3/6/10/18px 内边距，`DesignSystemTest` 如实失败。随后将间距收敛为 4/8/12/16px，没有删除或放宽测试。

最终结果：**596 项，失败 0，错误 0，跳过 0；BUILD SUCCESS；生成 `target/billing.jar`。**

## 7. 修改范围

本轮两项阻断修复涉及：

- `src/main/java/com/billing/BillingApplication.java`
- `src/main/java/com/billing/ui/dashboard/DashboardController.java`
- `src/main/java/com/billing/ui/shell/ThemeManager.java`
- `src/main/resources/css/base.css`
- `src/main/resources/css/theme-light.css`
- `src/main/resources/css/theme-dark.css`
- `src/main/resources/fxml/dashboard.fxml`
- `src/main/resources/fxml/shell.fxml`
- `src/test/java/com/billing/support/UiSnapshotTool.java`
- `src/test/java/com/billing/ui/LayoutGeometryTest.java`
- `src/test/java/com/billing/ui/SettingsAndThemeTest.java`

工作区还包含此前已批准并保留的个人中心、修改密码和管理员重置初始密码相关阶段三改动。本轮没有覆盖或回退这些成果，安全检查点会按文件级范围一并保护。

## 8. 敏感信息与 Git 检查

- 待提交首页截图只含临时夹具金额和项目内测试路径，不含真实账本数据。
- `target/` 中临时数据库、备份、日志和构建产物均由 `.gitignore` 排除。
- 未发现数据库、备份、日志、私钥、密钥、真实 PIN、真实密码或用户配置进入待提交清单。
- 测试源码中的凭据字符串均为固定测试夹具，不是用户凭据。

## 9. 仍待用户确认的视觉差异

两个 P0 技术阻断已经关闭，但当前实现与 1586×992 参考图仍有非阻断的高保真差异：顶部场景高度和标题位置、月份卡比例、提醒卡图标层级、指标卡插画占比、侧边栏密度和图表留白。根据阶段控制，这些差异不在本轮定向修复范围内，也没有借本轮进行重新设计。

## 10. 技术意见

**技术上建议两个阻断项验收通过；阶段三 D 仍保持“等待用户最终视觉确认”。**

只有用户明确认可本轮深色主题和大字号截图后，才能把 D 标记为正式通过；在此之前不进入阶段三 E/F。
