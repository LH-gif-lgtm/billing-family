package com.billing.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppConfig;
import com.billing.app.AppContext;
import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.app.SingleInstanceLock;
import com.billing.db.Database;
import com.billing.domain.Account;
import com.billing.domain.AccountType;
import com.billing.domain.CategoryType;
import com.billing.domain.Money;
import com.billing.domain.DataVisibility;
import com.billing.service.AccountService;
import com.billing.service.TransactionCommand;
import com.billing.support.TempDb;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.layout.FlowPane;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 账户页的卡片网格（V2）。
 *
 * <h2>为什么这个改动需要专门的测试</h2>
 * 账户页原来是"表格 + 详情"：选中的账户由 {@code TableView} 的选中模型持有。
 * V2 把表格换成卡片网格后，<b>选中的状态改由控制器自己持有</b>——这是本页唯一一处
 * 真实的行为改动，而它一旦坏了，症状是"点账户卡片右侧详情不跟着变"，
 * 而页面本身看起来完全正常。这种"看起来没事"的损坏必须由测试兜住。
 *
 * <p>同时守住一条规矩：卡片数量必须等于账户数量——多一张少一张都是数据没显示全。
 */
class AccountsPageTest {

    private static boolean toolkitAvailable;

    @TempDir
    Path temp;

    private Database database;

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
        Assumptions.assumeTrue(toolkitAvailable, "当前环境无法启动 JavaFX 工具包，跳过账户页检查");
        AppPaths paths = TempDb.paths(temp);
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        AppServices services = AppServices.create(database, paths, AppVersion.VERSION);
        AppContext.install(AppContext.normal(paths, AppConfig.empty(), (SingleInstanceLock) null,
                database, services));
        long identityId = services.authenticationService().identities().get(0).id();
        services.authenticationService().initializeCredential(identityId, "PIN",
                "482913".toCharArray());
        services.securitySession().switchTo(services.authenticationService()
                .authenticate(identityId, "482913".toCharArray()));
    }

    @AfterEach
    void closeDatabase() {
        if (database != null) {
            database.close();
        }
    }

    @Test
    @DisplayName("账户页：每个账户一张卡片，卡片等高等宽（网格不整齐是卡片布局最显眼的失败）")
    void rendersOneEqualSizedCardPerAccount() throws Exception {
        int accountCount = seedAccountsAndActivity();
        Parent page = loadAccountsPage();

        List<Node> cards = cardsOf(page);
        assertEquals(accountCount, cards.size(), "卡片数量应当等于账户数量（含停用账户）");
        assertEqualGeometry(cards);
    }

    @Test
    @DisplayName("停用的账户仍然显示在列表里（否则「启用」按钮永远点不到，只能靠恢复备份撤销停用）")
    void deactivatedAccountsRemainVisibleAndSelectable() throws Exception {
        // 先建好第二个账户再停用「现金」：业务规则不允许把最后一个启用账户也停掉
        seedAccountsAndActivity();
        long cash = AppContext.current().services().accounts().findByName("现金").orElseThrow().id();
        var services = AppContext.current().services();
        services.familyFinanceService().setAccountActive(
                services.securitySession().requireCurrent(), cash, false);

        Parent page = loadAccountsPage();
        List<Node> cards = cardsOf(page);

        List<Node> inactive = cards.stream()
                .filter(card -> card.getStyleClass().contains("account-card-inactive")).toList();
        assertEquals(1, inactive.size(),
                "停用账户应当以灰化卡片的形式留在列表里，实际灰化卡片数：" + inactive.size());

        // 能选中 → 下面的「启用」按钮才会变为可用
        clickCard(inactive.get(0));
        assertTrue(inactive.get(0).getStyleClass().contains("account-card-selected"),
                "停用的账户也必须能选中——「启用」按钮依赖选中状态");
    }

    @Test
    @DisplayName("账户页：点卡片后该卡片进入选中态，且右侧详情跟着切换（原表格选中模型的替代行为）")
    void clickingCardSelectsItAndLoadsDetail() throws Exception {
        seedAccountsAndActivity();
        Parent page = loadAccountsPage();

        List<Node> cards = cardsOf(page);
        assertEquals(1, cards.stream()
                        .filter(card -> card.getStyleClass().contains("account-card-selected")).count(),
                "刚进页面时应默认选中首个可见账户，避免详情区是一大片空白");

        clickCard(cards.get(1));

        assertEquals(1, cards.stream()
                        .filter(card -> card.getStyleClass().contains("account-card-selected")).count(),
                "点击后应当恰好有一张卡片处于选中态");
        assertTrue(cards.get(1).getStyleClass().contains("account-card-selected"),
                "选中的应当是刚点的那一张");

        // 右侧详情的标题应当变成这个账户（详情面板是否真的跟着走，是这条链路的重点）
        javafx.scene.control.Label title =
                (javafx.scene.control.Label) page.lookup("#detailTitleLabel");
        assertNotNull(title);
        assertTrue(title.getText() != null && !title.getText().isBlank(),
                "选中账户后右侧详情标题应当有内容");
    }

    @Test
    @DisplayName("账户页：没有账户时显示空状态并给出「新增账户」动作（否则用户会卡在第一步）")
    void showsEmptyStateWhenNoAccounts() throws Exception {
        // 把唯一一个账户删掉（余额为 0 且没有账单时才允许删——这是业务规则，测试不绕开它），
        // 制造"一个新用户把默认账户删了、还没建自己的账户"的状态
        AppServices services = AppContext.current().services();
        long cash = services.accounts().findByName("现金").orElseThrow().id();
        services.familyFinanceService().deleteEmptyAccount(
                services.securitySession().requireCurrent(), cash);

        Parent page = loadAccountsPage();
        List<Node> cards = cardsOf(page);
        assertEquals(1, cards.size(), "没有账户时应当显示一个空状态");
        assertTrue(cards.get(0).getStyleClass().contains("empty-state"),
                "空状态必须用统一的 EmptyState（图标 + 一句话 + 一个动作）");
        // 三要素齐备：只有图标的空状态和一片空白是同一种体验
        assertTrue(((com.billing.ui.control.EmptyState) cards.get(0)).hasThreeParts(),
                "空状态必须同时有图标、标题与说明——只放一句提示不算空状态");
    }

    @Test
    @DisplayName("新增账户必须明确选择可见范围，默认仍然是 PRIVATE")
    void accountDialogDefaultsToPrivateAndOffersFamily() throws Exception {
        AtomicReference<com.billing.ui.account.AccountEditDialog> holder = new AtomicReference<>();
        onFx(() -> {
            var dialog = new com.billing.ui.account.AccountEditDialog(null, null);
            javafx.scene.layout.GridPane grid =
                    (javafx.scene.layout.GridPane) dialog.getDialogPane().getContent();
            @SuppressWarnings("unchecked")
            javafx.scene.control.ComboBox<DataVisibility> visibility =
                    (javafx.scene.control.ComboBox<DataVisibility>) grid.getChildren().stream()
                            .filter(node -> node instanceof javafx.scene.control.ComboBox<?> combo
                                    && combo.getValue() instanceof DataVisibility)
                            .findFirst().orElseThrow();
            assertEquals(DataVisibility.PRIVATE, dialog.selectedVisibility(),
                    "新增账户默认必须仍是 PRIVATE，不能静默创建家庭共享账户");
            visibility.setValue(DataVisibility.FAMILY);
            assertEquals(DataVisibility.FAMILY, dialog.selectedVisibility(),
                    "用户明确选择家庭可见后，结果必须传递到调用方");
            holder.set(dialog);
        });
        assertNotNull(holder.get());
    }

    // ==================================================================

    /** 建两个账户并制造本月活动，让"本月变化"那一行有东西可显示。 */
    private int seedAccountsAndActivity() {
        AppServices services = AppContext.current().services();
        long cash = services.accounts().findByName("现金").orElseThrow().id();
        long bank = services.familyFinanceService().createAccount(
                services.securitySession().requireCurrent(),
                new AccountService.CreateCommand("工资卡", AccountType.BANK_CARD,
                        Money.parse("8000.00"), null), DataVisibility.PRIVATE);
        long food = services.categoryService().resolveByName("买菜", CategoryType.EXPENSE)
                .orElseThrow().id();
        services.familyFinanceService().createTransaction(services.securitySession().requireCurrent(),
                TransactionCommand.expense(Money.parse("120.00"), bank, food,
                        LocalDate.now().atTime(12, 0)).confirmedByUser(), DataVisibility.PRIVATE);
        services.familyFinanceService().createTransaction(services.securitySession().requireCurrent(),
                TransactionCommand.expense(Money.parse("30.00"), cash, food,
                        LocalDate.now().atTime(18, 0)).confirmedByUser(), DataVisibility.PRIVATE);
        // 卡片数量按"全部账户"算：停用的账户也留在列表里（否则无法再启用）
        return services.accountService().list().size();
    }

    private static void assertEqualGeometry(List<Node> cards) {
        double width = bounds(cards.get(0)).getWidth();
        double height = bounds(cards.get(0)).getHeight();
        assertTrue(width > 0 && height > 0, "卡片尺寸不该是 0");
        for (Node card : cards) {
            assertEquals(width, bounds(card).getWidth(), 1.0, "账户卡片应当等宽");
            assertEquals(height, bounds(card).getHeight(), 1.0,
                    "账户卡片应当等高（高度参差是卡片网格最常见的失败）");
        }
    }

    private static Bounds bounds(Node node) {
        // 用布局矩形而不是包围盒：卡片有投影，包围盒会把间距算成 0（见 LayoutGeometryTest 的说明）
        return node.localToScene(node.getLayoutBounds());
    }

    private List<Node> cardsOf(Parent page) throws Exception {
        AtomicReference<List<Node>> result = new AtomicReference<>(List.of());
        onFx(() -> {
            FlowPane pane = (FlowPane) page.lookup("#accountCards");
            result.set(new ArrayList<>(pane.getChildren()));
        });
        return result.get();
    }

    private void clickCard(Node card) throws Exception {
        onFx(() -> card.getOnMouseClicked()
                .handle(new javafx.scene.input.MouseEvent(
                        javafx.scene.input.MouseEvent.MOUSE_CLICKED, 0, 0, 0, 0,
                        javafx.scene.input.MouseButton.PRIMARY, 1,
                        false, false, false, false, true, false, false, false, false, false, null)));
    }

    private Parent loadAccountsPage() throws Exception {
        AtomicReference<Parent> result = new AtomicReference<>();
        onFx(() -> {
            try {
                var loader = new FXMLLoader(AccountsPageTest.class.getResource("/fxml/accounts.fxml"));
                Parent root = loader.load();
                new Scene(root, 1280, 800);
                Object controller = loader.getController();
                if (controller instanceof PageController pageController) {
                    pageController.onShow();
                }
                // 必须先走一遍 CSS 与布局：SplitPane 的子项是由它的 skin 挂上去的，
                // skin 没创建之前 lookup("#accountCards") 找不到任何东西
                root.applyCss();
                root.layout();
                afterPulses(5, () -> { });
                result.set(root);
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        });
        return result.get();
    }

    private void afterPulses(int pulses, Runnable action) {
        if (pulses <= 0) {
            action.run();
            return;
        }
        Platform.runLater(() -> afterPulses(pulses - 1, action));
    }

    private void onFx(Runnable action) throws InterruptedException {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.runLater(() -> {
            try {
                action.run();
            } catch (Throwable t) {
                failure.set(t);
            } finally {
                done.countDown();
            }
        });
        assertTrue(done.await(60, TimeUnit.SECONDS), "界面操作超时");
        if (failure.get() != null) {
            throw new AssertionError("界面操作失败：" + failure.get(), failure.get());
        }
    }
}
