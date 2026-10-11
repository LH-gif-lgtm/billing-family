package com.billing.ui;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import com.billing.app.AppConfig;
import com.billing.app.AppContext;
import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.app.SingleInstanceLock;
import com.billing.db.Database;
import com.billing.support.TempDb;
import java.nio.file.Path;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 样式表能不能被 JavaFX 真正解析（V3 修正新增）。
 *
 * <h2>为什么单靠"读 CSS 文本"的测试不够</h2>
 * 我们早就有一个 {@code DesignSystemTest} 在按文本检查样式（字号刻度、硬编码色值、间距…），
 * 它全部通过。但真实发生过这件事：样式表里少了一个大括号的写法，
 * **JavaFX 的 CSS 解析器从那一行起丢弃了后面全部规则**——页签选中态、主按钮主色、
 * 输入框占位符色、账户卡片表面同时失效。
 *
 * <p>而这一切**没有任何测试变红**：文本检查只看规则内容、看不到解析中断；
 * 对比度测试量到的是"白底黑字"，对比度反而更高，照样通过。
 * 唯一能发现它的是 JavaFX 自己——它把解析错误写进 {@code java.util.logging}，
 * 而日志没人看，于是界面上静默少了一半样式。
 *
 * <p>因此这个测试只做一件事：把三张样式表挂到真实场景上，**捕获 CSS 解析器的日志**，
 * 有任何一条警告/错误就失败。这是"样式表整体健康"的唯一可信判据。
 */
class StylesheetParseTest {

    /** JavaFX 的 CSS 解析器用它报错。 */
    private static final String CSS_PARSER_LOGGER = "javafx.css.CssParser";

    private static boolean toolkitAvailable;

    @TempDir
    Path temp;

    private Database database;

    @BeforeEach
    void installContext() {
        Assumptions.assumeTrue(toolkitAvailable, "当前环境无法启动 JavaFX 工具包，跳过样式表解析检查");
        // 外壳的控制器在初始化时会取 AppContext，因此这里要装一个真实的临时账本环境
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

    @BeforeAll
    static void startToolkit() {
        try {
            Platform.startup(() -> { });
            toolkitAvailable = true;
        } catch (IllegalStateException alreadyStarted) {
            toolkitAvailable = true;
        } catch (Throwable noDisplay) {
            toolkitAvailable = false;
        }
    }

    @Test
    @DisplayName("base.css + 深浅主题都能被 JavaFX 解析：没有任何一条被丢弃的规则")
    void stylesheetsParseWithoutErrors() throws Exception {
        Assumptions.assumeTrue(toolkitAvailable, "当前环境无法启动 JavaFX 工具包，跳过样式表解析检查");

        List<String> problems = new ArrayList<>();
        Logger logger = Logger.getLogger(CSS_PARSER_LOGGER);
        Handler collector = new Handler() {
            @Override
            public void publish(LogRecord record) {
                problems.add(record.getLevel() + ": " + record.getMessage());
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        logger.addHandler(collector);
        Level previousLevel = logger.getLevel();
        logger.setLevel(Level.ALL);
        try {
            for (String theme : List.of("/css/theme-light.css", "/css/theme-dark.css")) {
                renderWith(theme);
            }
        } finally {
            logger.removeHandler(collector);
            logger.setLevel(previousLevel);
        }

        // "Expected LBRACE" 这类错误就是解析中断的信号：那之后的所有规则都不会生效，
        // 而界面上表现成"某些样式莫名其妙没了"
        assertTrue(problems.isEmpty(),
                "样式表解析出问题（从出错那一行起，后面的规则全部会被丢弃）：\n"
                        + String.join("\n", problems));
    }

    /** 老老实实建一个 Scene、挂上样式表、走一遍布局——只有真正用到样式表时解析器才会工作。 */
    private void renderWith(String theme) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        List<Throwable> failures = new ArrayList<>();
        Platform.runLater(() -> {
            try {
                Parent root = new FXMLLoader(StylesheetParseTest.class.getResource("/fxml/shell.fxml"))
                        .load();
                Scene scene = new Scene(root, 1280, 800);
                scene.getStylesheets().addAll(
                        StylesheetParseTest.class.getResource(theme).toExternalForm(),
                        StylesheetParseTest.class.getResource("/css/base.css").toExternalForm());
                root.applyCss();
                root.layout();
            } catch (Throwable t) {
                failures.add(t);
            } finally {
                done.countDown();
            }
        });
        assertTrue(done.await(60, TimeUnit.SECONDS), "渲染超时：" + theme);
        if (!failures.isEmpty()) {
            throw new AssertionError("渲染失败：" + theme, failures.get(0));
        }
    }
}
