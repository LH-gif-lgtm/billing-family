# V6.1 可用性补丁报告（字号 / 弹窗 / 权限验证）

- 日期：2026-11-18
- 触发：用户反馈「字体需要大一些，弹窗窗口很小，很多人看着不舒服」「库存权限保存没用」
- 范围：只改 UI 显示尺寸、弹窗尺寸与库存权限保存前验证；**不改 Schema、不改财务政策、不改正式账本**
- 代码提交：`0850f7e`（`feat(v6.1): enlarge font scale options and dialogs; auto reverify inventory permissions`）

## 1. 字号

| 项目 | 结果 |
|---|---|
| 档位 | 90% / 100% / 115% / 130% / **150% / 175% / 200%** |
| 设置位置 | 左侧「设置」→「显示」→「字号」 |
| 生效方式 | 选择后立即保存，不需要重启 |
| 缩放范围 | 表格、按钮、间距、登录窗口、主要弹窗 |
| 安全上限 | `ThemeManager.clampScale` 仍限制 0.8–2.0 |
| 测试 | `SettingsAndThemeTest` 6/0；`DialogSizingTest` 2/0 |

## 2. 弹窗

统一入口：`ThemeManager.applyDialogSize(DialogPane, baseWidth, baseHeight)`

- 弹窗有独立 Scene，原实现不会继承主窗口根节点字号；现在显式设置字号；
- 宽度最多随字号放大 1.5 倍，高度最多 1.3 倍，避免 200% 时超出屏幕；
- 覆盖：
  - 登录窗口 960×660（内容上限 900×600）
  - 首次 PIN/二次验证 640×300，输入框 460×42
  - 错误提示 720×320
  - 危险/普通确认 700×260
  - 启动提示/环境警告 640–680 宽
  - 账户、余额调整、预算、固定账单、交易详情/作废、凭据修改
  - 导入向导 900×620
  - 商贸表单 720 宽、详情 780 宽、文本输入 620 宽
  - 家庭中心文本/选择弹窗 620 宽
- 测试：`FxmlLoadTest` 13/0、`AllButtonsSmokeTest` 1/0、`UiErrorsTest` 6/0；正式全量 1350/0/0/23。

## 3. 库存权限保存

旧行为：

- 登录超过 5 分钟后，点「保存功能权限/保存仓权限」直接调用 Service；
- Service 拒绝并返回 Toast「需要再次验证身份」；
- 用户看不到 PIN 输入框，只能重启程序，误以为按钮失效。

新行为：

1. 点击保存前先 `needsRecentVerification` 判断；
2. 需要时自动弹出 `MemberLoginDialog.reverify`；
3. 验证成功 `adoptReverified` 后继续保存；
4. 用户取消验证则本次不保存，权限保持原样；
5. `SecuritySession.notifyPermissionsChanged` 隔离单个页面监听器异常，避免授权已写入却反向报“保存失败”。

测试：`SecuritySessionListenerTest` 1/0；正式全量中 Trade UI/权限测试通过。

## 4. 候选与验收

| 项目 | 值 |
|---|---|
| sourceCommit | `0850f7ee28e93cd50754ded11da5bb834172f2df` |
| ZIP | `build/r12-portable/BillingRC-2.1.0-portable.zip` |
| ZIP SHA-256 | `d14369e4b7b8568180200db61b0bb8b8d51b65e293640ef222d732a736edc1da` |
| ZIP 大小/条目 | 77 228 325 字节 / 206 项 |
| JAR SHA-256 | `ea2e27840d11b2760cebd74d59c2673b4deb44b63b203f31e93e383825996d28` |
| 运行时 | Eclipse Temurin 21.0.13+9 |
| 两次构建 | 逐字节一致（`d14369e4…` ×2） |
| 来源 | `RC_PROVENANCE_VERIFIED`，243 哈希 / 0 失败，formalSourceDiff=UNCHANGED |
| 双部署/恢复/损坏拒绝 | `PORTABLE_DEPLOYMENT_VERIFIED` |
| 中文/空格路径 | `PORTABLE_UNICODE_PATH_VERIFIED` |
| ZIP 页面冒烟 | DATASETS / INVENTORY_AI 均 exit 0 且 FXML 实际加载 |
| 许可证 | 37/37 OK；Temurin 21.0.13 OK；13 素材 OK |
| OSV | 依赖闭包未变；控制套件 `OSV_DEPENDENCY_CONTROLS_VERIFIED` |

## 5. 限制

- 200% 字号已提供并做尺寸计算测试，但未在真实 200% 系统缩放的多显示器环境逐页截图；
- 混合 DPI/多显示器仍 NOT_VERIFIED；
- 13 张素材未改变，哈希不变；
- Mimosa 深度扫描结论 INCONCLUSIVE（4 条既有 `tools` 静态 advisory，未涉及本轮 UI 文件），不据此宣称项目安全；
- 本候选仍为 `FINAL_RELEASE_PENDING_USER_APPROVAL`，不得直接接入真实家庭账本。

## 6. 用户操作

1. 解压新 ZIP（完整解压，不要直接双击压缩包内 exe）；
2. 打开「设置」→「字号」→ 选 `150%` 或 `175%`；
3. 打开任意弹窗（如「账户 → 新增账户」「库存 → 权限」）确认窗口同步变大；
4. 库存权限：登录超过 5 分钟后保存，应自动弹出 PIN 验证框；
5. 按 `V61_MANUAL_ACCEPTANCE_PLAN.md` 的 T31 记录结果。
