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
import com.billing.db.Database;
import com.billing.domain.CategoryType;
import com.billing.domain.FamilyRole;
import com.billing.security.AccessContext;
import com.billing.service.CategoryService;
import com.billing.support.TempDb;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 分类页写按钮的角色禁用回归（PERM-P0-CATEGORY-01，验收项 14）。
 *
 * <p>后端守卫由 {@code com.billing.security.CategoryAuthorizationTest} 覆盖；
 * 这里验证 UI 层与后端口径一致：访客进入分类页时写按钮全部禁用、只读信息完整可见，
 * 且身份切换后重新进入页面按钮状态立即跟随。
 */
class CategoryPageRoleGatingTest {

    private static boolean toolkitAvailable;

    @TempDir
    Path temp;

    private Database database;
    private AppServices services;
    private AccessContext admin;
    private AccessContext member;
    private AccessContext guest;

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
        Assumptions.assumeTrue(toolkitAvailable,
                "当前环境无法启动 JavaFX 工具包，跳过分类页检查");
        AppPaths paths = TempDb.paths(temp);
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        services = AppServices.create(database, paths, AppVersion.VERSION);
        AppContext.install(AppContext.normal(paths, AppConfig.empty(), null, database, services));
        long adminId = services.authenticationService().identities().get(0).id();
        services.authenticationService().initializeCredential(adminId, "PIN", "357735".toCharArray());
        admin = services.authenticationService().authenticate(adminId, "357735".toCharArray());
        services.securitySession().switchTo(admin);
        member = register("补验成员B", FamilyRole.MEMBER, "468864");
        guest = register("补验访客D", FamilyRole.GUEST, "579975");
        services.categoryService().create(new CategoryService.CreateCommand(
                "补验买菜", CategoryType.EXPENSE, null, null));
    }

    @AfterEach
    void closeDatabase() {
        if (database != null) {
            database.close();
        }
    }

    private AccessContext register(String name, FamilyRole role, String pin) {
        long memberId = services.memberService().create(name, null);
        long identityId = services.authenticationService().registerIdentity(
                services.securitySession().currentOrNull(), memberId, role);
        services.authenticationService().initializeCredential(identityId, "PIN", pin.toCharArray());
        return services.authenticationService().authenticate(identityId, pin.toCharArray());
    }

    /** 加载分类页并返回已布局的根节点（按钮经 lookup 取得，控制器字段是私有的）。 */
    private Parent loadPage() throws Exception {
        AtomicReference<Parent> rootRef = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                var loader = new FXMLLoader(
                        CategoryPageRoleGatingTest.class.getResource("/fxml/categories.fxml"));
                Parent root = loader.load();
                root.getProperties().put("controller", loader.getController());
                new Scene(root, 1280, 800);
                if (loader.getController() instanceof PageController pageController) {
                    pageController.onShow();
                }
                root.applyCss();
                root.layout();
                rootRef.set(root);
            } catch (Throwable t) {
                failure.set(t);
            } finally {
                done.countDown();
            }
        });
        assertTrue(done.await(60, TimeUnit.SECONDS), "界面加载超时");
        if (failure.get() != null) {
            throw new AssertionError("分类页加载失败：" + failure.get(), failure.get());
        }
        return rootRef.get();
    }

    private Button button(Parent root, String id) {
        Button button = (Button) root.lookup("#" + id);
        assertNotNull(button, "分类页应存在按钮 #" + id);
        return button;
    }

    @Test
    @DisplayName("管理员进入分类页：写按钮可用")
    void adminSeesWriteButtonsEnabled() throws Exception {
        Parent page = loadPage();
        assertFalse(button(page, "btnAddRoot").isDisable(), "管理员应可新增一级分类");
        assertFalse(button(page, "btnAddChild").isDisable(), "默认选中首个分类后应可新增子分类");
        assertFalse(button(page, "btnRename").isDisable(), "管理员应可改名");
        assertFalse(button(page, "btnDeactivate").isDisable(), "启用中的分类对管理员应可停用");
    }

    @Test
    @DisplayName("访客进入分类页：全部写按钮禁用，只读信息完整可见")
    void guestSeesWriteButtonsDisabledWithReadonlyViewIntact() throws Exception {
        services.securitySession().switchTo(guest);
        Parent page = loadPage();

        assertTrue(button(page, "btnAddRoot").isDisable(), "访客不得新增一级分类");
        assertTrue(button(page, "btnAddChild").isDisable(), "访客不得新增子分类");
        assertTrue(button(page, "btnRename").isDisable(), "访客不得改名");
        assertTrue(button(page, "btnDeactivate").isDisable(), "访客不得停用");
        assertTrue(button(page, "btnActivate").isDisable(), "访客不得恢复");

        @SuppressWarnings("unchecked")
        TableView<Object> table = (TableView<Object>) page.lookup("#categoryTable");
        assertNotNull(table, "分类表应存在");
        assertFalse(table.getItems().isEmpty(), "访客仍应看到完整分类树（只读）");

        Label summary = (Label) page.lookup("#summaryLabel");
        assertNotNull(summary, "分类概览应存在");
        assertNotNull(summary.getText());
        assertFalse(summary.getText().isBlank(), "分类概览文案对访客照常显示");
    }

    @Test
    @DisplayName("身份切换后重新进入页面：按钮状态立即跟随新角色")
    void buttonStateFollowsIdentitySwitchOnReentry() throws Exception {
        Parent adminView = loadPage();
        assertFalse(button(adminView, "btnAddRoot").isDisable(), "管理员视角：写按钮可用");

        services.securitySession().switchTo(guest);
        Parent guestView = loadPage();
        assertTrue(button(guestView, "btnAddRoot").isDisable(), "切换为访客后写按钮应立即禁用");

        services.securitySession().switchTo(member);
        Parent memberView = loadPage();
        assertFalse(button(memberView, "btnAddRoot").isDisable(), "切换为普通成员后写按钮恢复可用");
    }

    @Test
    void logoutDisablesPreviouslyWritablePageWithoutRecreatingIt() throws Exception {
        Parent page = loadPage();
        onFx(() -> services.securitySession().logout());
        assertAllDisabled(page);
    }

    @Test
    void revokedSessionOnReentryDisablesButtonsAndClearsLoading() throws Exception {
        Parent page = loadPage();
        services.authenticationService().logout(admin);
        onFx(() -> ((PageController) page.getProperties().get("controller")).onShow());
        assertAllDisabled(page);
        assertFalse(page.lookup("#loadingOverlay").isVisible());
    }

    @Test
    void sameCachedPageUpdatesAfterMemberSwitchAndThenLogout() throws Exception {
        Parent page = loadPage();
        onFx(() -> {
            services.securitySession().switchTo(guest);
            ((PageController) page.getProperties().get("controller")).onShow();
        });
        assertAllDisabled(page);
        onFx(() -> {
            services.securitySession().switchTo(member);
            ((PageController) page.getProperties().get("controller")).onShow();
        });
        assertFalse(button(page, "btnAddRoot").isDisable());
        onFx(() -> services.securitySession().logout());
        assertAllDisabled(page);
    }

    private void assertAllDisabled(Parent page) {
        for (String id : java.util.List.of("btnAddRoot", "btnAddChild", "btnRename",
                "btnDeactivate", "btnActivate")) assertTrue(button(page, id).isDisable(), id);
    }

    private void onFx(Runnable action) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.runLater(() -> {
            try { action.run(); }
            catch (Throwable thrown) { failure.set(thrown); }
            finally { done.countDown(); }
        });
        assertTrue(done.await(10, TimeUnit.SECONDS));
        if (failure.get() != null) throw new AssertionError(failure.get());
    }
}
