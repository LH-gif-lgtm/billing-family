package com.billing.ui;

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
import com.billing.domain.FamilyRole;
import com.billing.domain.DataVisibility;
import com.billing.domain.Money;
import com.billing.security.AccessContext;
import com.billing.service.CategoryService;
import com.billing.service.TransactionCommand;
import com.billing.support.TempDb;
import com.billing.ui.shell.NavItem;
import com.billing.ui.shell.PageLoader;
import com.billing.ui.shell.ThemeManager;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TabPane;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 阶段三 E 第二批：家庭协作页面的结构、权限状态和大字号布局回归。 */
class FamilyCollaborationUiTest {

    private static boolean toolkitAvailable;

    @TempDir Path temp;
    private Database database;
    private AppServices services;
    private AccessContext admin;
    private long guestIdentityId;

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

    @BeforeEach
    void installContext() {
        Assumptions.assumeTrue(toolkitAvailable, "当前环境无法启动 JavaFX 工具包");
        AppPaths paths = TempDb.paths(temp);
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        services = AppServices.create(database, paths, AppVersion.VERSION);
        AppContext.install(AppContext.normal(paths, AppConfig.empty(), (SingleInstanceLock) null,
                database, services));
        long adminId = services.authenticationService().identities().get(0).id();
        services.authenticationService().initializeCredential(adminId, "PIN", "482913".toCharArray());
        admin = services.authenticationService().authenticate(adminId, "482913".toCharArray());
        services.securitySession().switchTo(admin);

        long memberId = services.memberService().create("访客测试", null);
        guestIdentityId = services.authenticationService().registerIdentity(admin, memberId, FamilyRole.GUEST);
        services.authenticationService().initializeCredential(guestIdentityId, "PIN", "246802".toCharArray());
    }

    @AfterEach
    void closeDatabase() {
        if (database != null) database.close();
    }

    @Test
    @DisplayName("隐私授权资源列表包含当前成员自己的 PRIVATE 账单")
    void grantResourceChoicesIncludeOwnedPrivateTransactions() throws Exception {
        long accountId = services.familyFinanceService().accounts(admin, false).get(0).id();
        long categoryId = services.categoryService().create(new CategoryService.CreateCommand(
                "家庭授权测试分类", com.billing.domain.CategoryType.EXPENSE, null, null));
        services.familyFinanceService().createTransaction(admin,
                TransactionCommand.expense(Money.parse("31.50"), accountId, categoryId,
                        java.time.LocalDateTime.of(2026, 10, 2, 12, 0))
                        .withRemark("私人午餐").confirmedByUser(), DataVisibility.PRIVATE);

        Parent page = loadAndShow(NavItem.FAMILY, 1440, 900, false, false);
        @SuppressWarnings("unchecked")
        ComboBox<String> resource = (ComboBox<String>) page.lookup("#resourceChoice");
        assertTrue(resource.getItems().stream().anyMatch(item -> item.contains("私人午餐")),
                "家庭中心必须把成员自己的 PRIVATE 账单作为可授权资源列出");
        assertTrue(resource.getItems().stream().anyMatch(item -> item.startsWith("账单 ·")),
                "账单资源必须有明确的类型前缀");
    }

    @Test
    @DisplayName("家庭中心包含概览、成员、可见性与隐私授权四个清晰区域")
    void familyCenterHasCompleteCollaborationSurface() throws Exception {
        Parent page = loadAndShow(NavItem.FAMILY, 1440, 900, false, false);
        assertNotNull(page.lookup("#memberCountLabel"));
        assertNotNull(page.lookup("#accountCountLabel"));
        assertNotNull(page.lookup("#privacyCountLabel"));
        TabPane tabs = (TabPane) page.lookup("#collaborationTabs");
        assertNotNull(tabs);
        assertTrue(tabs.getTabs().stream().anyMatch(tab -> "账户可见性".equals(tab.getText())));
        assertTrue(tabs.getTabs().stream().anyMatch(tab -> "隐私授权".equals(tab.getText())));
        assertNotNull(page.lookup("#grantButton"));
        assertNotNull(page.lookup("#revokeButton"));
        assertTrue(page.lookupAll(".member-row-status").stream()
                .map(node -> ((Label) node).getText())
                .allMatch(text -> List.of("已启用", "已停用", "待首次设置").contains(text)),
                "成员状态必须显示为用户可理解的中文");

        Button changeRole = (Button) page.lookup("#changeRoleButton");
        Button deactivate = (Button) page.lookup("#deactivateButton");
        assertTrue(changeRole.isDisabled());
        assertTrue(deactivate.isDisabled());
        onFx(() -> {
            ((ListView<?>) page.lookup("#identityList")).getSelectionModel().selectFirst();
            return null;
        });
        assertFalse(changeRole.isDisabled());
        assertFalse(deactivate.isDisabled());

        onFx(() -> {
            tabs.getSelectionModel().select(2);
            page.applyCss();
            page.layout();
            return null;
        });
        assertTrue(page.lookupAll(".grant-step-card").size() == 2,
                "隐私授权应按资源、成员两步展示");
        assertTrue(((ComboBox<?>) page.lookup("#resourceChoice")).getMaxWidth() <= 420);
        assertTrue(((ComboBox<?>) page.lookup("#granteeChoice")).getMaxWidth() <= 420);
    }

    @Test
    @DisplayName("访客不能使用管理员成员操作，个人中心不显示管理员恢复卡")
    void guestSeesReadOnlyPermissionState() throws Exception {
        services.securitySession().switchTo(services.authenticationService()
                .authenticate(guestIdentityId, "246802".toCharArray()));
        Parent family = loadAndShow(NavItem.FAMILY, 1280, 800, false, false);
        assertTrue(((Button) family.lookup("#addMemberButton")).isDisabled());
        assertTrue(((Button) family.lookup("#changeRoleButton")).isDisabled());
        assertTrue(((Button) family.lookup("#deactivateButton")).isDisabled());

        Parent profile = loadAndShow(NavItem.PROFILE, 1280, 800, false, false);
        VBox adminReset = (VBox) profile.lookup("#adminResetCard");
        assertNotNull(adminReset);
        assertFalse(adminReset.isVisible());
        assertFalse(adminReset.isManaged());
    }

    @Test
    @DisplayName("个人中心保留凭据、身份切换、退出和权限入口")
    void profileKeepsAllSecurityActions() throws Exception {
        Parent profile = loadAndShow(NavItem.PROFILE, 1440, 900, false, false);
        for (String id : List.of("#btnChangeCredential", "#btnResetCredential",
                "#btnProfileSwitch", "#btnProfileLogout", "#btnFamilyPermissions")) {
            assertNotNull(profile.lookup(id), "缺少个人中心操作：" + id);
        }
        assertTrue(((VBox) profile.lookup("#adminResetCard")).isVisible());
        assertNotNull(profile.lookup(".profile-risk-note"));
        assertNotNull(profile.lookup(".profile-security-caption"));
    }

    @Test
    @DisplayName("第二批三页在深色与 150% 大字号的三种验收尺寸均可完成布局")
    void pagesRenderAcrossThemesSizesAndLargeFont() throws Exception {
        int[][] sizes = {{1280, 800}, {1440, 900}, {1586, 992}};
        for (NavItem item : List.of(NavItem.FAMILY, NavItem.MEMBER, NavItem.PROFILE)) {
            for (int[] size : sizes) {
                Parent normal = loadAndShow(item, size[0], size[1], true, false);
                assertTrue(normal.getLayoutBounds().getWidth() >= 0);
            }
            Parent large = loadAndShow(item, 1280, 960, false, true);
            assertTrue(large.getStyleClass().contains(ThemeManager.LARGE_FONT_STYLE_CLASS));
        }
    }

    private Parent loadAndShow(NavItem item, int width, int height, boolean dark, boolean large)
            throws Exception {
        return onFx(() -> {
            PageLoader loader = new PageLoader();
            Parent page = loader.load(item);
            loader.notifyShown(item);
            Scene scene = new Scene(page, width, height);
            scene.getStylesheets().addAll(
                    FamilyCollaborationUiTest.class.getResource(
                            dark ? "/css/theme-dark.css" : "/css/theme-light.css").toExternalForm(),
                    FamilyCollaborationUiTest.class.getResource("/css/base.css").toExternalForm());
            double scale = large ? 1.5 : 1.0;
            page.setStyle("-fx-font-size: " + (ThemeManager.BASE_FONT_SIZE * scale) + "px;");
            ThemeManager.updateFontScaleStyleClass(page, scale);
            page.applyCss();
            page.layout();
            return page;
        });
    }

    private static <T> T onFx(Callable<T> action) throws Exception {
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                result.set(action.call());
            } catch (Throwable t) {
                failure.set(t);
            } finally {
                done.countDown();
            }
        });
        assertTrue(done.await(45, TimeUnit.SECONDS), "JavaFX 页面布局超时");
        if (failure.get() != null) throw new AssertionError("JavaFX 页面布局失败", failure.get());
        return result.get();
    }
}
