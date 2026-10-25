package com.billing.support;

import com.billing.app.AppContext;
import com.billing.db.Database;
import com.billing.domain.FamilyRole;
import com.billing.ui.shell.ThemeManager;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Explicit manual tool: real FXML, real Stage, authorized services and disposable SQLite only. */
class Phase4FSnapshotTool {
    @TempDir Path temp;

    @Test
    void captureFinalAcceptanceMatrix() throws Exception {
        Path output = Path.of("target", "ui-snapshots-phase4f").toAbsolutePath();
        Files.createDirectories(output);
        E5IntelligenceSnapshotTool renderer = new E5IntelligenceSnapshotTool();
        try (Database database = renderer.openTemp(temp.resolve("rich"))) {
            E5IntelligenceSnapshotTool.seedIntelligenceHistory(true);
            String[] names = {"overview", "risks", "advice", "summary", "health"};
            for (int tab = 0; tab < names.length; tab++) {
                for (String theme : new String[]{ThemeManager.THEME_LIGHT, ThemeManager.THEME_DARK}) {
                    renderer.renderIntelligenceAt(output.resolve(names[tab] + "-" + theme + "-1586x992.png"),
                            theme, 1586, 992, 1.0, tab, null);
                }
                renderer.renderIntelligenceAt(output.resolve(names[tab] + "-light-1280x800.png"),
                        ThemeManager.THEME_LIGHT, 1280, 800, 1.0, tab, null);
                renderer.renderIntelligenceAt(output.resolve(names[tab] + "-large150-1280x800.png"),
                        ThemeManager.THEME_LIGHT, 1280, 800, 1.5, tab, null);
            }
            renderer.renderIntelligenceAt(output.resolve("overview-light-1440x900.png"),
                    ThemeManager.THEME_LIGHT, 1440, 900, 1.0, 0, null);
            renderer.renderIntelligenceAt(output.resolve("overview-family-1440x900.png"),
                    ThemeManager.THEME_LIGHT, 1440, 900, 1.0, 0, "family");
            renderer.renderIntelligenceAt(output.resolve("recommendation-large150-1280x800.png"),
                    ThemeManager.THEME_LIGHT, 1280, 800, 1.5, 2, null);
            renderer.renderIntelligenceExpandedAt(output.resolve("advice-expanded-1440x900.png"),
                    ThemeManager.THEME_LIGHT, 1440, 900, 1.0, 2);
            renderer.renderIntelligenceExpandedAt(output.resolve("health-expanded-1440x900.png"),
                    ThemeManager.THEME_LIGHT, 1440, 900, 1.0, 4);
            renderer.renderDashboardInsightAt(output.resolve("dashboard-light-1586x992.png"),
                    ThemeManager.THEME_LIGHT, 1586, 992, 1.0);
            renderer.renderDashboardInsightAt(output.resolve("dashboard-dark-1280x800.png"),
                    ThemeManager.THEME_DARK, 1280, 800, 1.0);
            renderer.renderDashboardInsightAt(output.resolve("dashboard-large150-1280x800.png"),
                    ThemeManager.THEME_LIGHT, 1280, 800, 1.5);
            var services = AppContext.current().services();
            var admin = services.securitySession().currentOrNull();
            long member = services.memberService().create("合成访客", "仅用于阶段F截图");
            long identity = services.authenticationService().registerIdentity(admin, member, FamilyRole.GUEST);
            services.authenticationService().initializeCredential(identity, "PIN", "724816".toCharArray());
            services.securitySession().switchTo(services.authenticationService()
                    .authenticate(identity, "724816".toCharArray()));
            renderer.renderIntelligenceAt(output.resolve("overview-guest-1280x800.png"),
                    ThemeManager.THEME_LIGHT, 1280, 800, 1.0, 0, null);
            services.securitySession().logout();
            renderer.renderIntelligenceAt(output.resolve("overview-no-permission-1280x800.png"),
                    ThemeManager.THEME_LIGHT, 1280, 800, 1.0, 0, null);
        }
        try (Database database = renderer.openTemp(temp.resolve("empty"))) {
            renderer.renderIntelligenceAt(output.resolve("overview-empty-1280x800.png"),
                    ThemeManager.THEME_LIGHT, 1280, 800, 1.0, 0, null);
            renderer.renderIntelligenceAt(output.resolve("health-empty-1280x800.png"),
                    ThemeManager.THEME_LIGHT, 1280, 800, 1.0, 4, null);
        }
        try (Database database = renderer.openTemp(temp.resolve("historical-only"))) {
            var services = AppContext.current().services();
            var actor = services.securitySession().currentOrNull();
            long cash = services.accounts().findByName("现金").orElseThrow().id();
            long category = services.categoryService().resolveByName("外卖",
                    com.billing.domain.CategoryType.EXPENSE).orElseThrow().id();
            for (int month = 4; month <= 9; month++) {
                services.familyFinanceService().createTransaction(actor,
                        com.billing.service.TransactionCommand.expense(
                                com.billing.domain.Money.parse("60"), cash, category,
                                java.time.LocalDateTime.of(2026, month, 5, 9, 0))
                                .withRemark("合成网络月费").confirmedByUser(),
                        com.billing.domain.DataVisibility.PRIVATE);
            }
            renderer.renderIntelligenceAt(output.resolve("overview-historical-no-current-1440x900.png"),
                    ThemeManager.THEME_LIGHT, 1440, 900, 1.0, 0, null);
        }
        Database failed = renderer.openTemp(temp.resolve("unavailable"));
        failed.close();
        renderer.renderIntelligenceAt(output.resolve("overview-failed-1280x800.png"),
                ThemeManager.THEME_LIGHT, 1280, 800, 1.0, 0, null);
        E5IntelligenceSnapshotTool.assertNoRenderFailures();
        try (var images = Files.list(output)) {
            var pngs = images.filter(path -> path.toString().endsWith(".png")).toList();
            org.junit.jupiter.api.Assertions.assertEquals(34, pngs.size());
            for (Path image : pngs) {
                var png = javax.imageio.ImageIO.read(image.toFile());
                org.junit.jupiter.api.Assertions.assertNotNull(png, image.toString());
                org.junit.jupiter.api.Assertions.assertTrue(png.getWidth() >= 1280,
                        "必须保存实际Stage内容截图，而不是空占位");
            }
        }
    }
}
