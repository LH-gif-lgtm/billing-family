package com.billing.ui.shell;

/**
 * 一级导航项（含阶段二家庭协作与个人中心，见 docs/DESIGN.md §4）。
 *
 * <p>把"模块做什么"与"计划在第几阶段实现"写进枚举，而不是散落在各处注释里：
 * 骨架阶段尚未实现的模块在界面上禁用并显示计划阶段，用户与开发者看到的进度完全一致。
 *
 * <p>V2 增加了 {@link #icon} 与 {@link #group}：侧边栏按分组展示并配矢量图标
 * （见 docs/V2_UI_DESIGN.md §10）。这两个字段只影响"怎么显示"，与页面功能无关。
 */
public enum NavItem {

    DASHBOARD("总览", "本月收支结余、账户总资产、趋势与分类占比、最近账单与快速记账", 11, "/fxml/dashboard.fxml", "dashboard", NavGroup.DAILY),
    NEW_TXN("记一笔", "支出 / 收入 / 转账的录入入口，带重复与异常金额防呆", 9, "/fxml/txn_edit.fxml", "plus", NavGroup.DAILY),
    TXN("账单", "按关键词、日期、分类、账户、成员、金额区间查询与批量操作", 9, "/fxml/txn_list.fxml", "txn", NavGroup.DAILY),
    ACCOUNT("账户", "现金 / 银行卡 / 微信 / 支付宝等账户，余额构成与余额调整", 8, "/fxml/accounts.fxml", "account", NavGroup.DAILY),
    CATEGORY("分类", "两级收支分类的维护，停用不影响历史统计", 8, "/fxml/categories.fxml", "category", NavGroup.DAILY),
    /** 兼容旧调用方的别名；页面与“家庭中心”相同，不再作为独立侧边栏入口。 */
    MEMBER("家庭成员", "成员身份、角色与隐私授权管理", 8, "/fxml/family_center.fxml", "member", NavGroup.DAILY),
    FAMILY("家庭中心", "登录身份、隐私授权、账户可见性、家庭收支计划与储蓄目标", 2, "/fxml/family_center.fxml", "security", NavGroup.DAILY),
    REPORT("财务分析", "月度、分类、日/月趋势、年度与账户维度的报表", 11, "/fxml/reports.fxml", "report", NavGroup.ANALYSIS),
    DATASETS("数据集（25）", "25 个正式业务数据集的筛选、多字段排序、分组、汇总、分页与导出", 18,
            "/fxml/datasets.fxml", "report", NavGroup.ANALYSIS),
    INVENTORY_AI("智能库存", "临时参数下的安全库存、补货建议、需求预测、多仓调拨与库存风险分析", 18,
            "/fxml/decision_center.fxml", "report", NavGroup.ANALYSIS),
    BUDGET("预算", "月度 / 年度 · 总预算 / 分类预算，80% / 100% / 120% 三级提醒", 10, "/fxml/budgets.fxml", "budget", NavGroup.ANALYSIS),
    RECURRING("固定账单", "房租、宽带等周期性账单：到期生成待确认草稿，确认后才入账", 10, "/fxml/recurring.fxml", "recurring", NavGroup.ANALYSIS),
    INTELLIGENCE("智能财务中心", "本地智能分析：风险发现、智能建议、月度总结与健康指标，全部离线计算", 16, "/fxml/intelligence.fxml", "report", NavGroup.ANALYSIS),
    IMPORT("数据导入", "Excel / CSV 导入向导：解析 → 校验 → 预览 → 备份 → 事务导入", 12, "/fxml/import.fxml", "import", NavGroup.ANALYSIS),
    PROFILE("个人中心", "查看当前身份、切换家庭成员并安全退出登录", 3, "/fxml/profile.fxml", "member", NavGroup.SYSTEM),
    SECURITY("数据安全", "备份、恢复、数据库检查、余额体检与数据修复", 13, "/fxml/security.fxml", "security", NavGroup.SYSTEM),
    SETTINGS("设置", "数据管理（位置/备份/恢复）、显示主题、备份策略、操作日志", 15, "/fxml/settings.fxml", "settings", NavGroup.SYSTEM),
    TRADE("商贸经营", "商品、采购、销售、库存、往来、资金与会计的本地工作台", 17, "/fxml/trade_workbench.fxml", "txn", NavGroup.TRADE);

    /**
     * 侧边栏分组（V2）。
     *
     * <p>菜单平铺对用户是负担：分组后"日常记账"与"系统维护"在视觉上分开，
     * 用户找东西时先定位组、再定位项。分组只是显示层的组织，不改变任何页面行为。
     */
    public enum NavGroup {

        DAILY("日常"),
        ANALYSIS("分析"),
        SYSTEM("系统"),
        TRADE("商贸");

        private final String label;

        NavGroup(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    private final String label;
    private final String description;
    private final int plannedStage;
    private final String fxmlPath;
    private final String icon;
    private final NavGroup group;

    NavItem(String label, String description, int plannedStage, String fxmlPath, String icon,
            NavGroup group) {
        this.label = label;
        this.description = description;
        this.plannedStage = plannedStage;
        this.fxmlPath = fxmlPath;
        this.icon = icon;
        this.group = group;
    }

    /** 图标名（见 {@code ui/control/AppIcon}）。 */
    public String icon() {
        return icon;
    }

    /** 侧边栏分组。 */
    public NavGroup group() {
        return group;
    }

    public String label() {
        return label;
    }

    /** 该模块负责什么（用于骨架阶段的占位说明）。 */
    public String description() {
        return description;
    }

    /** 计划实现的阶段编号（见 docs/DESIGN.md §16）。 */
    public int plannedStage() {
        return plannedStage;
    }

    /** 页面文件路径；为 null 表示尚未实现（界面显示占位说明）。 */
    public String fxmlPath() {
        return fxmlPath;
    }

    /**
     * 是否已可用。
     *
     * <p>进度开关集中在 {@link #fxmlPath}：有页面的模块自动可用，没有的显示"该模块将在阶段 N 实现"。
     * 这样每完成一个阶段只需给枚举补一个路径，不会出现"菜单能点但页面是空的"。
     */
    public boolean availableInCurrentStage() {
        return fxmlPath != null;
    }

    /**
     * 是否作为独立入口显示在侧边栏和命令面板。
     *
     * <p>{@link #MEMBER} 与 {@link #FAMILY} 指向同一页面；保留前者只为兼容已有测试/工具，
     * 用户界面只保留“家庭中心”，避免两个菜单打开同一页。
     */
    public boolean visibleInNavigation() {
        return this != MEMBER;
    }
}
