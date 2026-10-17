# Billing V2.0 阶段三 E 第二批页面升级验收报告

验收日期：2026-10-17

分支：`phase3-ui-upgrade`

第一批稳定检查点：`2bc4855588fc8ce72f1877ce102aa81877af0964`（已核对存在）

本批开发起点：`48395973bad61c138c9aeb31b7ce1bc9f66fd09c`

本批实现检查点：`f14d880bf26343684ca2f4a3b6981d82339eeb13`

## 1. 验收结论

阶段三 E 第二批限定范围已经完成技术验收：家庭中心、成员管理、个人中心、隐私授权及账户可见性均沿用既有暖系桌面设计系统升级；原有 Service、权限模型、数据库结构和财务算法未修改。

专项回归和完整 Maven 回归均通过，真实 JavaFX 截图未发现渲染异常。技术上建议通过第二批，最终视觉接受仍由用户确认。完成本报告及安全检查点后暂停，不进入第三批或第四阶段。

## 2. 页面升级内容

### 2.1 家庭中心

- 新增暖系家庭协作页头、本地离线状态、成员/可见账户/有效授权摘要卡。
- 将成员、账户可见性、隐私授权、家庭预算与储蓄目标组织为清晰页签。
- 保留家庭预算、储蓄目标及全部原有服务入口。
- 列表高度、操作区和说明信息适配窄窗口与大字号。

### 2.2 成员管理

- 统一管理员、普通成员、访客的角色说明和视觉标签。
- 优化新增、改名、默认身份、停用、恢复等操作区。
- 非管理员与未选择成员时，管理操作在界面层即时禁用；服务层权限校验保持不变。
- 停用操作继续使用原有二次确认流程。

### 2.3 个人中心

- 增加当前身份、安全状态与本地离线说明。
- 保留并重排修改密码/PIN、管理员恢复初始凭据、身份切换、退出登录、进入家庭权限中心等功能。
- 操作卡采用可换行布局，避免 1280 宽度和 150% 大字号下重叠。
- 密码/PIN 不在页面或截图中明文展示。

### 2.4 隐私授权及账户可见性

- 清晰解释“家庭公开 / 个人公开 / 个人隐私 / 显式授权 / 撤销授权”的影响范围。
- 账户可见性保存、发放授权和撤销授权均保留现有身份复核流程。
- 游客和无写权限身份不可通过按钮状态绕过操作限制。
- 授权状态仍由原有授权查询链实时读取，未增加旁路缓存。

## 3. 现有功能与安全链保留

- 家庭管理员、普通成员、访客三类角色保持不变。
- 成员新增、改名、默认身份、停用和恢复能力保持不变。
- 本地密码/PIN 修改、管理员重置、成员切换和退出登录保持不变。
- 家庭公开、个人公开、个人隐私、显式授权和授权撤销保持不变。
- 敏感操作继续调用原有验证与 Service；未修改数据库迁移、财务计算和权限服务。
- 身份切换后的状态清理、授权撤销后的即时拒绝由既有安全测试覆盖。

## 4. 页面结构说明

当前产品原有导航中“家庭中心”和“家庭成员”均进入 `family_center.fxml`；成员管理、账户可见性和隐私授权是同一协作中心内的独立页签。本批保留该既有结构，没有复制业务逻辑或建立第二套权限入口。

`members.fxml` 作为兼容页面同步采用相同视觉语言，但当前主导航仍以家庭协作中心页签为正式入口。

## 5. 真实 JavaFX 截图

截图目录：`docs/screenshots/phase3-e-batch2/`

共 26 张 PNG，另有 1 份渲染结果记录。截图通过真实 JavaFX `Stage`、临时 SQLite 账本和合成数据生成，不包含真实用户数据。

覆盖内容：

- 家庭中心：1280×800、1440×900、1586×992、深色、150% 大字号、访客无权限、空数据。
- 成员管理：三种标准尺寸、深色、150% 大字号、空数据、停用确认弹窗。
- 个人中心：三种标准尺寸、深色、150% 大字号、访客状态、空数据、修改凭据弹窗。
- 账户可见性：1586×992 浅色。
- 隐私授权：1586×992 浅色/深色、授权确认弹窗。

关键截图：

- `batch2-family-light-1586x992.png`
- `batch2-family-dark-1586x992.png`
- `batch2-family-large-1280x960.png`
- `batch2-family-guest-no-permission-1280x800.png`
- `batch2-account-visibility-light-1586x992.png`
- `batch2-privacy-grants-light-1586x992.png`
- `batch2-profile-light-1586x992.png`
- `batch2-profile-large-1280x960.png`
- `batch2-member-deactivate-dialog.png`
- `batch2-credential-change-dialog.png`

`_failures.txt` 记录为“无渲染异常”。

## 6. 测试结果

### 6.1 UI、权限与交互专项测试

执行范围包括：

- `FamilyCollaborationUiTest`
- `FxmlLoadTest`
- `StylesheetParseTest`
- `StyleApplicationTest`
- `DesignSystemTest`
- `FamilySecurityTest`
- `FamilyFinanceAuthorizationTest`
- `ShellUiTest`

本批最终专项运行均通过；其中主要组合回归为 46 项通过，设计令牌与页面适配复核为 18 项通过，均为 0 失败、0 错误、0 跳过。

### 6.2 完整 Maven 回归

命令：`mvn -B clean verify`

- 测试：600
- 失败：0
- 错误：0
- 跳过：0
- 构建：`BUILD SUCCESS`
- 产物：`target/billing.jar`

首次完整回归曾发现 3 个新增 CSS 值不在既有设计刻度内；已改为项目标准字号、间距和圆角，并在最终完整回归中全部通过。该过程没有修改测试放宽规则。

## 7. 修改文件

业务 UI：

- `src/main/java/com/billing/ui/family/FamilyCenterController.java`
- `src/main/resources/fxml/family_center.fxml`
- `src/main/resources/fxml/members.fxml`
- `src/main/resources/fxml/profile.fxml`
- `src/main/resources/css/base.css`

测试与验收材料：

- `src/test/java/com/billing/ui/FamilyCollaborationUiTest.java`
- `src/test/java/com/billing/support/UiSnapshotTool.java`
- `docs/screenshots/phase3-e-batch2/*`
- `docs/V2_PHASE3_E_BATCH2_ACCEPTANCE.md`

## 8. Git 与数据安全检查

- 未提交真实数据库、SQLite 文件、备份、日志、密钥或用户配置。
- 测试账号与 PIN 仅存在于临时测试账本生成逻辑，均为合成数据。
- 截图只使用临时目录中的合成账本。
- 未修改数据库迁移、权限 Service、财务 Service 或真实账本。

## 9. 已知事项

- 家庭中心与家庭成员沿用既有的同页签式导航，因此两者的默认成员页截图内容一致；这不是权限或数据重复实现。
- 本批未改变导航架构。若后续希望两个侧边栏入口默认定位不同页签，应作为单独的导航体验优化评审，不应在本批隐式改变。
- 用户确认本批视觉效果前，不开始阶段三 E 第三批。
