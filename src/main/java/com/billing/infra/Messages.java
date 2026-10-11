package com.billing.infra;

/**
 * 全部面向用户的中文文案（单一来源）。
 *
 * <p>V1 已冻结为纯中文界面，不引入 locale / 多语言资源机制（见 docs/V1_FROZEN_SPEC.md §2.2）。
 * 把文案集中在这里的目的不是国际化，而是：① 保证同一件事在界面各处说法一致；② 便于统一检查
 * 文案是否符合"说人话"的要求（G-45）；③ 将来真要做多语言时，替换本类为 ResourceBundle 是纯增量改造。
 *
 * <p>禁止在 Controller、Service 中直接写字面量文案。
 */
public final class Messages {

    private Messages() {
    }

    /** 窗口与品牌。 */
    public static final class App {
        public static final String WINDOW_TITLE = "家庭账本 — Billing";
        public static final String BRAND = "家庭账本";
        public static final String TAGLINE = "完全离线 · 安心记账";
        public static final String STATUSBAR_PLACEHOLDER = "就绪";

        private App() {
        }
    }

    /** V2 外壳（侧边栏 / 顶栏）文案。 */
    public static final class Shell {
        /** 顶栏主题按钮（显示"点击后会变成什么"，而不是当前值）。 */
        public static final String THEME_TO_LIGHT = "浅色";
        public static final String THEME_TO_DARK = "深色";
        public static final String THEME_TOOLTIP_TEMPLATE = "当前为%s主题，点击切换为%s";
        public static final String THEME_SWITCHED_TEMPLATE = "已切换为%s主题";

        private Shell() {
        }
    }

    /** V2 总览页文案。 */
    public static final class Dashboard {
        /** 「需要处理」区块标题：有事要动手。 */
        public static final String ATTENTION_ACTION = "需要处理";
        /** 「需要处理」区块标题：没事。措辞要让人一眼扫过去就知道不用停。 */
        public static final String ATTENTION_CLEAR = "需要处理 · 都正常";

        private Dashboard() {
        }
    }

    /** V2 命令面板（Ctrl+K）文案。 */
    public static final class Palette {
        public static final String TITLE = "命令面板";
        public static final String PROMPT = "输入页面名或动作，例如「预算」「备份」「主题」";
        public static final String HINT = "Enter 执行 · ↑↓ 选择 · Esc 关闭";
        public static final String CANCEL = "关闭";

        public static final String GROUP_PAGE = "页面";
        public static final String GROUP_ACTION = "动作";
        public static final String GROUP_VIEW = "位置与显示";

        public static final String NEW_TXN = "记一笔（新账）";
        public static final String TOGGLE_THEME = "切换浅色 / 深色主题";
        public static final String OPEN_DATA_DIR = "打开数据目录";
        public static final String OPEN_BACKUP_DIR = "打开备份目录";
        public static final String OPEN_LOG_DIR = "打开日志目录";

        private Palette() {
        }
    }

    /** 主按钮与常用动作。 */
    public static final class Action {
        public static final String NEW_TXN = "记一笔";
        public static final String OPEN_DATA_DIR = "查看数据位置";
        public static final String CHANGE_DATA_DIR = "修改位置";
        public static final String OPEN_BACKUP_DIR = "打开备份目录";
        public static final String OPEN_CONFIG_DIR = "打开配置目录";
        public static final String CLOSE = "关闭";
        public static final String OK = "知道了";

        private Action() {
        }
    }

    /** 状态栏与侧边栏底部状态。 */
    public static final class Status {
        public static final String DATA_LOCATION_PREFIX = "数据位置：";
        /** 侧边栏底部的数据库状态（V2：把 schema 版本一并说清，便于支持时核对）。 */
        public static final String DB_READY_TEMPLATE = "数据库正常\nschema v%d";
        public static final String DB_NOT_READY = "数据库状态：未初始化";
        public static final String BACKUP_NONE = "尚无备份";
        public static final String PENDING_NONE = "无待确认账单";
        public static final String PENDING_COUNT_TEMPLATE = "待确认账单 %d 笔（点击处理）";

        private Status() {
        }
    }

    /** 数据目录回退提示（G-39：必须显式提示，禁止静默切换）。 */
    public static final class FallbackNotice {
        public static final String TITLE = "当前程序目录不可写";
        public static final String HEADER = "为保证数据正常保存，Billing 已自动切换存储位置";
        public static final String BODY_TEMPLATE = """
                原程序目录不可写，Billing 已把数据存储位置切换至：

                %s

                你之后可以在「设置 → 数据管理」中查看或修改数据位置。""";

        private FallbackNotice() {
        }
    }

    /** 环境警告（云同步目录、磁盘空间不足等）。 */
    public static final class EnvironmentWarning {
        public static final String TITLE = "请注意数据存放位置";

        private EnvironmentWarning() {
        }
    }

    /** 启动失败与单实例提示。 */
    public static final class Startup {
        public static final String ALREADY_RUNNING_TITLE = "Billing 已在运行";
        public static final String ALREADY_RUNNING_BODY =
                "已经有一个 Billing 窗口在运行，为避免两份数据同时修改，本次启动将退出。";
        public static final String FAILED_TITLE = "Billing 启动失败";
        public static final String FAILED_BODY_TEMPLATE = """
                程序未能正常启动。

                数据没有被修改。详细信息已写入日志文件。

                %s

                日志目录：%s""";

        public static final String DB_ERROR_TITLE = "账本文件可能存在异常";
        public static final String DB_ERROR_HEADER = "为保护数据，Billing 没有继续启动";
        public static final String DB_ERROR_BODY_TEMPLATE = """
                检测到数据库存在问题：

                %s

                建议：
                1. 先不要继续操作，也不要删除任何文件；
                2. 打开数据目录，确认 billing.db 是否被其他程序占用；
                3. 立即把整个 data 目录复制一份留底；
                4. 若无法恢复，可用备份目录中的最近备份替换数据文件。

                数据目录：%s
                日志目录：%s""";
        public static final String DB_ISSUE_TITLE = "数据体检提醒";

        private Startup() {
        }
    }

    /** 模块占位提示（骨架阶段用，后续阶段逐个替换为真实页面）。 */
    public static final class Placeholder {
        public static final String NOT_IMPLEMENTED_TEMPLATE = "该模块将在阶段 %d 实现";
        public static final String NEW_TXN_TOAST = "「记一笔」将在阶段 9 实现";

        private Placeholder() {
        }
    }
}
