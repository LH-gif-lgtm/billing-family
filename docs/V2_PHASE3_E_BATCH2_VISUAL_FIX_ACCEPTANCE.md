# Billing V2.0 阶段三 E 第二批视觉定向修复验收报告

验收日期：2026-10-17

分支：`phase3-ui-upgrade`

修复起点（保留稳定检查点）：`4542212444ef926b598c9820badb84b6e7875a29`

实现与截图检查点：`8644efa`

## 1. 验收结论

第二批定向修复已完成技术验收。家庭中心、成员管理、隐私授权和个人中心的卡片比例、留白、字体层级、列表密度、表单排列、操作按钮及风险反馈已按既有 Billing 暖系设计系统精修。

原有成员管理 Service、登录安全、会话失效、身份切换、二次身份验证、授权即时撤销及权限校验保持不变；未修改财务算法、数据库结构、历史迁移或阶段二权限体系。

专项回归与完整 Maven 回归均通过。当前状态等待用户视觉确认，未进入阶段三 E 第三批或第四阶段。

## 2. 定向修复内容

### 2.1 家庭中心与成员管理

- 少量成员时列表高度随数据量收缩，消除大块无效空白。
- 成员改为紧凑信息卡，突出姓名、角色和启用状态。
- 内部状态转换为“已启用 / 待首次设置 / 已停用”等中文表达。
- “调整成员角色”和“停用成员登录”统一进入清晰的操作区。
- 未选择成员时操作按钮即时禁用，并显示选择提示；Service 端权限检查仍为最终安全边界。
- 停用前展示具体影响说明，随后继续执行既有二次身份验证流程。

### 2.2 隐私授权

- 表单按“先选择私人资源、再选择授权成员”拆成两个编号步骤。
- 下拉框限制到易读宽度，不再横向占满页面。
- 当前授权记录突出资源名称、授权人、被授权成员和授权范围。
- 资源名称来自现有、经过权限过滤的资源列表；技术 ID 不再作为主要展示内容。
- 撤销前明确提示对列表、统计和报表可见性的即时影响，再进入既有身份复核。
- 未扩大任何成员的数据访问范围，授权查询和撤销即时生效机制保持不变。

### 2.3 个人中心

- 重排当前身份、本机安全状态和离线存储说明的文字层级。
- 统一“修改 PIN 或密码”“恢复为首次设置状态”“安全切换成员”“退出当前身份”的按钮表达。
- 管理员重置凭据区域增加高风险说明，明确旧凭据失效及成员需重新设置。
- 底部卡片在标准窗口和 150% 大字号下可通过页面滚动完整访问。
- 密码、PIN 和其他敏感信息均未在页面或截图中明文显示。

### 2.4 通用确认弹窗

- 危险操作影响说明支持换行并设置安全宽度，避免长文本截断。
- 保留原确认、取消和身份复核行为，不改变业务执行顺序。

## 3. 真实 JavaFX 截图

截图目录：`docs/screenshots/phase3-e-batch2-fix/`

共 30 张 PNG，另有 1 份渲染结果记录。截图由真实 JavaFX `Stage`、临时 SQLite 账本和合成测试数据生成，不包含真实用户数据。

覆盖范围：

- 浅色主题：1280×800、1440×900、1586×992。
- 深色主题：1586×992。
- 150% 大字号：1280×960 等效验证窗口。
- 家庭中心、成员管理、隐私授权、账户可见性和个人中心。
- 访客无权限、空数据、成员停用、修改凭据、发放授权和撤销授权弹窗。

关键截图：

- `batch2-family-light-1280x800.png`
- `batch2-family-dark-1586x992.png`
- `batch2-family-large-1280x960.png`
- `batch2-privacy-grants-light-1280x800.png`
- `batch2-privacy-grants-dark-1586x992.png`
- `batch2-privacy-grants-large-1280x960.png`
- `batch2-privacy-revoke-dialog.png`
- `batch2-profile-light-1280x800.png`
- `batch2-profile-dark-1586x992.png`
- `batch2-profile-large-1280x960.png`

`_failures.txt` 记录为“无渲染异常”。

## 4. 功能与权限验证

- 管理员：成员角色调整、停用、凭据重置和授权管理入口按既有权限开放。
- 普通成员与访客：无权操作在界面禁用，Service 权限验证不变。
- 成员停用：显示影响说明，继续要求原有身份复核。
- 显式授权与撤销：资源来源仍受授权查询限制；撤销后沿用现有即时生效链路。
- 密码修改、成员切换和退出：沿用原登录安全及会话清理逻辑。
- 未选中成员：角色调整与停用操作不可执行。

## 5. 测试结果

### 5.1 UI、权限与交互专项回归

执行：

`mvn -B "-Dtest=FamilyCollaborationUiTest,FxmlLoadTest,StylesheetParseTest,DesignSystemTest,FamilySecurityTest,FamilyFinanceAuthorizationTest" test`

- 测试：45
- 失败：0
- 错误：0
- 跳过：0
- 构建：`BUILD SUCCESS`

### 5.2 完整 Maven 回归

执行：`mvn -B clean verify`

- 测试：600
- 失败：0
- 错误：0
- 跳过：0
- 构建：`BUILD SUCCESS`
- 产物：`target/billing.jar`

以上数字均来自各自一次真实运行，没有把不同命令结果相加。

## 6. 修改文件

业务 UI：

- `src/main/java/com/billing/ui/confirm/ConfirmDialogs.java`
- `src/main/java/com/billing/ui/family/FamilyCenterController.java`
- `src/main/resources/css/base.css`
- `src/main/resources/fxml/family_center.fxml`
- `src/main/resources/fxml/profile.fxml`

测试与验收材料：

- `src/test/java/com/billing/support/UiSnapshotTool.java`
- `src/test/java/com/billing/ui/FamilyCollaborationUiTest.java`
- `docs/screenshots/phase3-e-batch2-fix/*`
- `docs/V2_PHASE3_E_BATCH2_VISUAL_FIX_ACCEPTANCE.md`

## 7. Git 与数据安全

- 修复前稳定检查点完整保留：`4542212444ef926b598c9820badb84b6e7875a29`。
- 实现与截图检查点：`8644efa`。
- 未提交真实数据库、SQLite 文件、备份、日志、密码、PIN、密钥或用户配置。
- 截图仅使用临时账本及合成数据。
- 未修改财务 Service、权限 Service、数据库迁移或真实账本。

## 8. 已知事项与阶段控制

- “家庭中心”和“成员管理”继续沿用既有家庭协作中心页签结构，本轮未改变导航架构。
- 大字号验证使用项目既有 150% 字号模式；内容空间不足时保持滚动访问，不隐藏关键安全信息。
- 用户确认视觉效果前，本批仅可视为技术修复完成。
- 已暂停，不进入阶段三 E 第三批或第四阶段。
