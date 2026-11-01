package com.billing.ui.shell;

import com.billing.app.AppContext;
import com.billing.infra.Messages;
import com.billing.infra.OsIntegration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/**
 * 命令面板（V2 新增，{@code Ctrl+K}）。
 *
 * <h2>它解决什么问题</h2>
 * 十二个菜单项之后，"想去某个页面"要先用眼睛在侧边栏里找。键盘用户全程手不离键盘时，
 * 这个"找"的动作是纯粹的浪费。命令面板把"找"变成"打字"：
 * 敲「yu」能到预算，敲「bao」能到备份——不需要记住它在第几行。
 *
 * <h2>两条纪律</h2>
 * <ol>
 *   <li><b>面板里只有"打开某个地方"这类动作，没有任何新的业务能力</b>。
 *       它调用的仍然是 {@link PageNavigator}、{@link ThemeManager} 与既有的打开目录能力，
 *       因此"命令面板坏了"绝不会变成"数据坏了"——最坏情况是面板打不开。</li>
 *   <li><b>不做模糊搜索的玄学</b>：匹配规则是"名称、分组、关键词里出现过这段文字"，
 *       大小写不敏感。规则简单到用户可以预期："我打的字不在名字里，它就不该出现"。</li>
 * </ol>
 *
 * <p>未实现的模块<b>不出现在面板里</b>（与侧边栏一致：不可用的东西不该能被搜到）。
 */
public final class CommandPalette {

    /** 一条可执行的命令。 */
    public record Command(String label, String group, String keywords, Runnable action) {

        /** 供界面显示的分组前缀，例如「页面 · 预算」。 */
        public String displayText() {
            return group == null || group.isBlank() ? label : group + " · " + label;
        }
    }

    /**
     * 页面项的拼音关键词（V2）。
     *
     * <p>为什么需要它：中文输入法下用户常常是"先打拼音再选字"，打到一半就想直接回车；
     * 而英文用户或习惯用键盘的人也会先打 `yusuan`。没有拼音关键词时，打「yu」会一条都搜不到——
     * 一个"搜不到东西的搜索框"比没有搜索框更让人失望。
     *
     * <p>只覆盖当前可见模块名，不引入拼音库（那会是一个新依赖，而这里需要的就是十几个词）。
     */
    private static final Map<NavItem, String> PINYIN = new EnumMap<>(NavItem.class);

    static {
        PINYIN.put(NavItem.DASHBOARD, "zonglan dashboard gaikuang");
        PINYIN.put(NavItem.NEW_TXN, "jizhangji jiyibi xinzeng");
        PINYIN.put(NavItem.TXN, "zhangdan liushui mingxi txn");
        PINYIN.put(NavItem.ACCOUNT, "zhanghu yue balance account");
        PINYIN.put(NavItem.CATEGORY, "fenlei category");
        PINYIN.put(NavItem.MEMBER, "chengyuan jiaren member");
        PINYIN.put(NavItem.BUDGET, "yusuan budget");
        PINYIN.put(NavItem.RECURRING, "gudingzhangdan zhouqi recurring");
        PINYIN.put(NavItem.REPORT, "caiwufenxi baobiao report");
        PINYIN.put(NavItem.IMPORT, "daoru import excel csv");
        PINYIN.put(NavItem.SECURITY, "shuju anquan beifen huifu security backup");
        PINYIN.put(NavItem.SETTINGS, "shezhi settings");
    }

    private CommandPalette() {
    }

    /**
     * 可选命令的完整清单。
     *
     * <p>页面项由 {@link NavItem} 派生（因此菜单变了这里自动跟着变，不会出现"菜单里有、搜不到"），
     * 其余是几个跟"数据在哪、怎么显示"有关的动作。
     */
    public static List<Command> catalog() {
        List<Command> commands = new ArrayList<>();
        commands.add(new Command(Messages.Palette.NEW_TXN, Messages.Palette.GROUP_ACTION,
                "jizhang xinzeng new txn add 记账 记一笔 新增",
                // 只调 openNewTxn：它内部已经会切到「记一笔」并清空表单。
                // 再单独调一次 open(NEW_TXN) 是重复导航（会多走一遍切页逻辑），没有必要。
                PageNavigator::openNewTxn));
        for (NavItem item : NavItem.values()) {
            if (item == NavItem.NEW_TXN || !item.visibleInNavigation()
                    || !item.availableInCurrentStage()) {
                continue;
            }
            String keywords = (item.description() == null ? "" : item.description())
                    + " " + PINYIN.getOrDefault(item, "");
            commands.add(new Command(item.label(), Messages.Palette.GROUP_PAGE, keywords,
                    () -> PageNavigator.open(item)));
        }
        commands.add(new Command(Messages.Palette.TOGGLE_THEME, Messages.Palette.GROUP_VIEW,
                "theme dark light 主题 深色 浅色 显示", ThemeManager::toggleFromSettings));
        commands.add(new Command(Messages.Palette.OPEN_DATA_DIR, Messages.Palette.GROUP_VIEW,
                "data folder 数据 目录 位置 打开", () -> openDirectory(
                        AppContext.current().paths().dataDir())));
        commands.add(new Command(Messages.Palette.OPEN_BACKUP_DIR, Messages.Palette.GROUP_VIEW,
                "backup folder 备份 目录 打开", () -> openDirectory(
                        AppContext.current().paths().backupDir())));
        commands.add(new Command(Messages.Palette.OPEN_LOG_DIR, Messages.Palette.GROUP_VIEW,
                "log folder 日志 目录 打开", () -> openDirectory(
                        AppContext.current().paths().logDir())));
        return commands;
    }

    /**
     * 按输入过滤命令（纯函数，便于测试）。
     *
     * <p>空输入返回全部；否则匹配"显示文本或关键词里包含这段文字"（忽略大小写与首尾空格）。
     */
    public static List<Command> filter(List<Command> all, String query) {
        if (query == null || query.isBlank()) {
            return List.copyOf(all);
        }
        String needle = query.strip().toLowerCase(Locale.ROOT);
        List<Command> matched = new ArrayList<>();
        for (Command command : all) {
            String haystack = (command.displayText() + " " + command.keywords()).toLowerCase(Locale.ROOT);
            if (haystack.contains(needle)) {
                matched.add(command);
            }
        }
        return matched;
    }

    /**
     * 弹出命令面板并等待用户选择；选中则执行对应动作。
     *
     * <p>用 {@link Dialog} 而不是自制浮层：对话框自带 Esc 关闭、焦点管理、
     * "点了窗口外怎么办"这些行为，自己实现一遍只会得到一堆边界缺陷。
     */
    public static void show(Window owner) {
        List<Command> all = catalog();

        TextField input = new TextField();
        input.setPromptText(Messages.Palette.PROMPT);
        input.getStyleClass().add("palette-input");

        ListView<Command> list = new ListView<>(FXCollections.observableArrayList(all));
        list.setPrefSize(520, 340);
        list.setCellFactory(view -> new CommandCell());
        list.getStyleClass().add("palette-list");

        Label hint = new Label(Messages.Palette.HINT);
        hint.getStyleClass().add("hint-label");

        VBox content = new VBox(12, input, list, hint);
        content.setPrefWidth(560);

        Dialog<Command> dialog = new Dialog<>();
        dialog.setTitle(Messages.Palette.TITLE);
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().add(new ButtonType(
                Messages.Palette.CANCEL, ButtonBar.ButtonData.CANCEL_CLOSE));
        dialog.initOwner(owner);
        dialog.setResizable(true);

        // 输入即过滤，并把选中项拉回第一条：否则用户打了字但回车执行的仍是过滤前的那一条
        input.textProperty().addListener((observable, old, now) -> {
            list.getItems().setAll(filter(all, now));
            if (!list.getItems().isEmpty()) {
                list.getSelectionModel().select(0);
            }
        });
        list.setOnMouseClicked(event -> {
            if (event.getClickCount() == 1 && list.getSelectionModel().getSelectedItem() != null) {
                dialog.setResult(list.getSelectionModel().getSelectedItem());
                dialog.close();
            }
        });
        list.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER) {
                dialog.setResult(list.getSelectionModel().getSelectedItem());
                dialog.close();
            }
        });
        input.setOnKeyPressed(event -> {
            // ↑↓ 在输入框里也能移动选择：手不用离开键盘
            if (event.getCode() == KeyCode.DOWN) {
                list.getSelectionModel().selectNext();
                event.consume();
            } else if (event.getCode() == KeyCode.UP) {
                list.getSelectionModel().selectPrevious();
                event.consume();
            } else if (event.getCode() == KeyCode.ENTER) {
                dialog.setResult(list.getSelectionModel().getSelectedItem());
                dialog.close();
            }
        });

        list.getSelectionModel().select(0);
        javafx.application.Platform.runLater(input::requestFocus);

        dialog.showAndWait()
                .filter(command -> command.action() != null)
                .ifPresent(command -> runQuietly(command));
    }

    /**
     * 执行命令。
     *
     * <p>异常只记日志不弹错：命令面板的每一条都是"去某个地方"，
     * 某一条失败（例如系统不允许打开目录）不该让整个面板抛异常给用户。
     */
    private static void runQuietly(Command command) {
        try {
            command.action().run();
        } catch (RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger(CommandPalette.class)
                    .warn("命令「{}」执行失败：{}", command.label(), e.toString());
        }
    }

    private static void openDirectory(java.nio.file.Path dir) {
        if (!OsIntegration.openDirectory(dir)) {
            com.billing.ui.ToastCenter.show("无法自动打开目录，路径为：" + dir);
        }
    }

    /** 列表单元格：一行显示"分组 · 名称"，让"页面"和"动作"一眼分得开。 */
    private static final class CommandCell extends ListCell<Command> {

        @Override
        protected void updateItem(Command command, boolean empty) {
            super.updateItem(command, empty);
            if (empty || command == null) {
                setText(null);
                setGraphic(null);
                return;
            }
            Label group = new Label(command.group());
            group.getStyleClass().add("palette-group");
            Label label = new Label(command.label());
            label.getStyleClass().add("palette-label");
            HBox box = new HBox(12, group, label);
            box.setAlignment(Pos.CENTER_LEFT);
            HBox.setHgrow(label, Priority.ALWAYS);
            setText(null);
            setGraphic(box);
        }
    }
}
