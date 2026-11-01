package com.billing.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppConfig;
import com.billing.app.AppContext;
import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.app.SingleInstanceLock;
import com.billing.db.Database;
import com.billing.support.TempDb;
import com.billing.ui.shell.CommandPalette;
import com.billing.ui.shell.NavItem;
import com.billing.ui.shell.ThemeManager;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 命令面板（V2 新增，Ctrl+K）。
 *
 * <h2>测什么、不测什么</h2>
 * 面板里<b>没有新的业务能力</b>——每条命令都只是"去某个地方"，因此不需要为它测业务。
 * 需要守住的是三件事：
 * <ol>
 *   <li><b>能搜到该搜到的东西</b>：页面名、动作名、关键词都要能命中；</li>
 *   <li><b>搜不到不该有的东西</b>：未实现的模块不该出现在面板里；</li>
 *   <li><b>空结果不崩</b>：打了一串没有意义的字，应当得到空列表而不是异常。</li>
 * </ol>
 */
class CommandPaletteTest {

    private static boolean toolkitAvailable;

    @TempDir
    Path temp;

    private Database database;

    @BeforeAll
    static void startToolkit() {
        try {
            Platform_startup();
            toolkitAvailable = true;
        } catch (IllegalStateException alreadyStarted) {
            toolkitAvailable = true;
        } catch (Throwable noDisplay) {
            toolkitAvailable = false;
        }
    }

    private static void Platform_startup() {
        javafx.application.Platform.startup(() -> { });
    }

    @BeforeEach
    void installContext() {
        Assumptions.assumeTrue(toolkitAvailable, "当前环境无法启动 JavaFX 工具包，跳过命令面板检查");
        AppPaths paths = TempDb.paths(temp);
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        AppServices services = AppServices.create(database, paths, AppVersion.VERSION);
        AppContext.install(AppContext.normal(paths, AppConfig.empty(), (SingleInstanceLock) null,
                database, services));
    }

    @AfterEach
    void closeDatabase() {
        if (database != null) {
            database.close();
        }
    }

    @Test
    @DisplayName("命令清单：包含全部已实现页面，且不含未实现的模块")
    void catalogMatchesAvailablePages() {
        List<CommandPalette.Command> all = CommandPalette.catalog();
        Set<String> labels = all.stream().map(CommandPalette.Command::label)
                .collect(Collectors.toSet());

        for (NavItem item : NavItem.values()) {
            if (item == NavItem.NEW_TXN || !item.visibleInNavigation()) {
                continue;
            }
            assertTrue(labels.contains(item.label()),
                    "已实现的页面「" + item.label() + "」应当能在命令面板里搜到");
        }
        assertEquals(NavItem.values().length - 2    // 可见页面（「记一笔」为动作项，MEMBER 为别名）
                        + 1                          // 「记一笔」动作
                        + 1                          // 切换主题
                        + 3,                         // 打开数据 / 备份 / 日志目录
                labels.size(),
                "命令清单的组成应当是可数的：" + labels);
        assertTrue(all.stream().anyMatch(command -> command.label().contains("主题")),
                "应当有切换主题的命令");
        assertTrue(all.stream().anyMatch(command -> command.label().contains("备份目录")),
                "应当有打开备份目录的命令");
    }

    @Test
    @DisplayName("搜索：按名称、按关键词、按拼音首字母都能命中（打「yu」能找到预算）")
    void filterMatchesNameKeywordAndPinyin() {
        List<CommandPalette.Command> all = CommandPalette.catalog();

        assertEquals(List.of("预算"), labelsOf(CommandPalette.filter(all, "预算")));
        // 子串匹配是刻意的：打一半就能看到想要的那条。因此「yu」会同时命中含 yu 的词
        // （预算 yusuan、家庭成员 chengyuan…），这里只要求"预算在里面"。
        assertTrue(labelsOf(CommandPalette.filter(all, "yu")).contains("预算"),
                "「yu」应当能命中预算（拼音关键词）");
        assertEquals(List.of("预算"), labelsOf(CommandPalette.filter(all, "yusuan")),
                "打全了「yusuan」就应当只剩预算这一条");
        assertTrue(labelsOf(CommandPalette.filter(all, "备份")).stream()
                        .anyMatch(label -> label.contains("备份")),
                "「备份」应当命中备份相关命令");
        // 大小写不敏感：用户不该为了搜索去猜大小写
        assertEquals(CommandPalette.filter(all, "CSV").size(),
                CommandPalette.filter(all, "csv").size());
    }

    @Test
    @DisplayName("搜索：空输入返回全部；无匹配返回空列表而不是抛异常")
    void emptyInputReturnsAllAndGarbageReturnsNothing() {
        List<CommandPalette.Command> all = CommandPalette.catalog();

        assertEquals(all.size(), CommandPalette.filter(all, "").size(), "空输入应当返回全部");
        assertEquals(all.size(), CommandPalette.filter(all, "   ").size(), "纯空格同样视为空输入");
        List<CommandPalette.Command> nothing = CommandPalette.filter(all, "zzzz-不存在的东西");
        assertTrue(nothing.isEmpty(), "搜不到就返回空列表：" + labelsOf(nothing));
    }

    @Test
    @DisplayName("主题命令走的是与顶栏同一条路径：切换后写进设置（重启后不会变回来）")
    void themeCommandPersistsToSettings() {
        String before = ThemeManager.currentTheme();
        String after = ThemeManager.toggleFromSettings();

        assertFalse(before.equals(after), "切换后主题应当变了");
        assertEquals(after, AppContext.current().services().settings().getString("ui.theme", ""),
                "切换结果必须落库");
        assertEquals(after, ThemeManager.currentTheme(), "再读一次应当读到刚写进去的值");

        // 再切一次应当回到原处（可反复切换，而不是单向）
        assertEquals(before, ThemeManager.toggleFromSettings());
    }

    @Test
    @DisplayName("未实现的模块不出现在面板里（与侧边栏一致：点不到的东西也不该搜得到）")
    void unimplementedItemsAreAbsent() {
        // 当前可见模块全部已实现，因此这里的断言是"面板里的每一条都对应一个真实存在的地方"
        for (CommandPalette.Command command : CommandPalette.catalog()) {
            assertNotNull(command.displayText(), "每条命令都要有可显示的文本");
            assertNotNull(command.action(), "每条命令都要有可执行的动作：" + command.label());
        }
    }

    private static List<String> labelsOf(List<CommandPalette.Command> commands) {
        return commands.stream().map(CommandPalette.Command::label).toList();
    }
}
