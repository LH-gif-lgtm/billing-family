package com.billing.ui.account;

import com.billing.app.AppContext;
import com.billing.ui.PageController;
import com.billing.ui.ToastCenter;
import com.billing.ui.UiErrors;
import com.billing.ui.confirm.ConfirmDialogs;
import com.billing.ui.control.AppIcon;
import com.billing.ui.control.EmptyState;
import com.billing.ui.shell.NavItem;
import com.billing.ui.shell.PageNavigator;
import com.billing.ui.viewmodel.AccountDetailViewModel;
import com.billing.ui.viewmodel.AccountListViewModel;
import com.billing.ui.viewmodel.BalanceAdjustViewModel;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;

/**
 * 账户页控制器（P-08 / P-09）。
 *
 * <p>职责严格限定为三件事：<b>绑定</b>视图模型到控件、<b>弹出确认</b>（危险操作）、
 * <b>把异常交给统一错误出口</b>。所有业务判断都在视图模型与 Service 里，
 * 因此这个类里没有任何 {@code if} 形式的业务规则——它改起来不会影响正确性。
 *
 * <h2>V2：左侧由表格改为卡片网格</h2>
 * 账户页回答的问题是"我的钱在哪"，卡片让"每个账户有多少钱"一眼可数，表格则要求逐行读数字。
 * 卡片是动态生成的（账户数量与停用状态都在变），因此"当前选中哪个账户"由本类的
 * {@link #selection} 属性承担——原来这个状态放在 {@code TableView} 的选中模型里。
 *
 * <p>账户页只展示当前身份可见的账户余额与可见流水；不在卡片上显示“本月变化”，
 * 也不在详情中展示余额构成，避免通过前后余额或扣减关系反推他人私人交易。
 * 完整的可见资金流将在第五阶段专业报表的账户分析中提供，并明确“不可完整对账”。
 */
public class AccountsController implements PageController {

    @FXML private VBox loadingOverlay;
    @FXML private Label totalAssetsLabel;
    @FXML private Label summaryLabel;
    @FXML private FlowPane accountCards;
    @FXML private Button btnAddAccount;
    @FXML private Button btnRename;
    @FXML private Button btnAdjustBalance;
    @FXML private Button btnDeactivate;
    @FXML private Button btnActivate;
    @FXML private Button btnDeleteAccount;
    @FXML private Label deleteHintLabel;

    @FXML private Label detailTitleLabel;
    @FXML private Label consistencyWarningLabel;
    @FXML private Label computedBalanceLabel;
    @FXML private Label adjustmentsNoteLabel;
    @FXML private Label transactionCountLabel;
    @FXML private TableView<AccountDetailViewModel.BreakdownRow> breakdownTable;
    @FXML private TableColumn<AccountDetailViewModel.BreakdownRow, String> colBreakdownLabel;
    @FXML private TableColumn<AccountDetailViewModel.BreakdownRow, String> colBreakdownAmount;
    @FXML private TableView<AccountDetailViewModel.TxnRow> txnTable;
    @FXML private TableColumn<AccountDetailViewModel.TxnRow, String> colTxnTime;
    @FXML private TableColumn<AccountDetailViewModel.TxnRow, String> colTxnCategory;
    @FXML private TableColumn<AccountDetailViewModel.TxnRow, String> colTxnRemark;
    @FXML private TableColumn<AccountDetailViewModel.TxnRow, String> colTxnAmount;
    @FXML private TableColumn<AccountDetailViewModel.TxnRow, String> colTxnStatus;

    private final BooleanProperty loading = new SimpleBooleanProperty(false);

    /** 当前选中的账户行（V2：原来放在 TableView 的选中模型里，卡片网格没有选中模型）。 */
    private final ObjectProperty<AccountListViewModel.AccountRow> selection =
            new SimpleObjectProperty<>(null);

    private AccountListViewModel listViewModel;
    private AccountDetailViewModel detailViewModel;
    private BalanceAdjustViewModel adjustViewModel;

    @FXML
    private void initialize() {
        var services = AppContext.current().services();
        listViewModel = new AccountListViewModel(services.accountService(), services.transactionService(),
                services.familyFinanceService(), services.securitySession());
        detailViewModel = new AccountDetailViewModel(services.accountService(), services.transactionService(),
                services.familyFinanceService(), services.securitySession());
        adjustViewModel = new BalanceAdjustViewModel(services.accountService(), services.transactionService(),
                services.familyFinanceService(), services.securitySession());

        configureBreakdownTable();
        configureTransactionTable();
        bindLabels();
        bindButtons();
        bindSelection();
    }

    @Override
    public void onShow() {
        // 本地查询是毫秒级，遮罩通常一闪而过；它的真正用途是导入/备份这类慢操作（阶段 12/13）
        loading.set(true);
        try {
            listViewModel.reload();
            renderCards();
            java.util.stream.Stream.concat(listViewModel.activeAccounts().stream(),
                            listViewModel.inactiveAccounts().stream())
                    .findFirst()
                    .ifPresentOrElse(selection::set, () -> {
                        selection.set(null);
                        detailViewModel.clear();
                    });
        } catch (RuntimeException e) {
            UiErrors.show(window(), e);
        } finally {
            loading.set(false);
        }
    }

    /**
     * 生成账户卡片网格。
     *
     * <p>没有账户时显示空状态并直接给一个「新增账户」动作——账户页的空状态是最该被认真对待的
     * 一个：没有账户就无法记账，用户此刻唯一需要知道的事就是"先建一个账户"。
     */
    private void renderCards() {
        java.util.List<javafx.scene.Node> cards = new java.util.ArrayList<>();
        for (AccountListViewModel.AccountRow row : listViewModel.activeAccounts()) {
            cards.add(buildAccountCard(row));
        }
        // 停用的账户也要显示出来。
        // 只显示启用中的账户会造成一个死局：停用之后账户从界面上消失，
        // 而「启用」按钮必须先选中账户才能点——用户再也无法把它启用回来，
        // 只能靠恢复备份撤销这一步。停用只是"不再用于新记账"，历史数据仍然完整，
        // 因此它应当留在列表里（灰化显示，见 account-card-inactive）。
        for (AccountListViewModel.AccountRow row : listViewModel.inactiveAccounts()) {
            cards.add(buildAccountCard(row));
        }
        if (cards.isEmpty()) {
            EmptyState empty = EmptyState.of("account", "还没有账户",
                    "账户是记账的前提：现金、银行卡、微信、支付宝，先建一个就能开始记账。");
            empty.setAction("新增账户", this::addAccount);
            cards.add(empty);
        }
        accountCards.getChildren().setAll(cards);
    }

    private VBox buildAccountCard(AccountListViewModel.AccountRow row) {
        Label name = new Label(row.icon() + " " + row.name());
        name.getStyleClass().add("account-card-name");

        Label balance = new Label(row.balanceText());
        balance.getStyleClass().add("account-card-balance");
        // 余额为负（信用卡/欠款）标红：家庭账本里"负余额"是需要立刻解释的状态，不该和正数长得一样
        balance.getStyleClass().add(row.balanceMinor() < 0 ? "kpi-expense" : "kpi-normal");

        Label meta = new Label(row.typeLabel() + " · " + row.statusBadge());
        meta.getStyleClass().add("account-card-meta");

        VBox box = new VBox(4, name, balance, meta);
        box.getStyleClass().add("account-card");
        // 150% 大字号下也必须完整显示金额；左侧 FlowPane 在 1280px 窗口仍可容纳两列。
        box.setPrefWidth(224);
        // 记下这张卡对应的账户行，选中态刷新时据此比对（卡片每次 onShow 都会重建）
        box.getProperties().put("accountRow", row);
        if (!row.active()) {
            box.getStyleClass().add("account-card-inactive");
        }
        box.setOnMouseClicked(event -> selection.set(row));
        return box;
    }

    /** 把卡片高亮同步到当前选中项（卡片是重建的，因此每次选择都要重新刷一遍样式类）。 */
    private void refreshCardSelection() {
        AccountListViewModel.AccountRow current = selection.get();
        for (javafx.scene.Node node : accountCards.getChildren()) {
            node.getStyleClass().remove("account-card-selected");
            if (node.getProperties().get("accountRow") == current && current != null) {
                node.getStyleClass().add("account-card-selected");
            }
        }
    }

    private void configureBreakdownTable() {
        breakdownTable.setItems(detailViewModel.breakdown());
        colBreakdownLabel.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().label()));
        colBreakdownAmount.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().amountText()));
        breakdownTable.setPlaceholder(EmptyState.forTable("account", "还没有选择账户",
                "点左边任意一张账户卡片，这里会显示它的余额构成（收入 / 支出 / 转账 / 调整）。"));
    }

    private void configureTransactionTable() {
        txnTable.setItems(detailViewModel.transactions());
        colTxnTime.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().timeText()));
        colTxnCategory.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().categoryPath()));
        colTxnRemark.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().remarkText()));
        colTxnAmount.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().amountText()));
        colTxnStatus.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().statusLabel()));
        txnTable.setPlaceholder(EmptyState.forTable("txn", "这个账户还没有账单",
                "在这个账户上记一笔，流水就会出现在这里。"));
    }

    private void bindLabels() {
        totalAssetsLabel.textProperty().bind(listViewModel.totalAssetsTextProperty());
        summaryLabel.textProperty().bind(listViewModel.summaryTextProperty());
        detailTitleLabel.textProperty().bind(detailViewModel.titleProperty());
        computedBalanceLabel.textProperty().bind(detailViewModel.computedBalanceTextProperty());
        adjustmentsNoteLabel.textProperty().bind(detailViewModel.adjustmentsNoteProperty());
        consistencyWarningLabel.textProperty().bind(detailViewModel.consistencyWarningProperty());
        consistencyWarningLabel.visibleProperty().bind(
                detailViewModel.consistencyWarningProperty().isNotEmpty());
        consistencyWarningLabel.managedProperty().bind(consistencyWarningLabel.visibleProperty());
        transactionCountLabel.textProperty().bind(Bindings.size(detailViewModel.transactions())
                .asString("共 %d 笔"));
        // 加载遮罩绑定到 loading 属性（不能绑定后再 setVisible，JavaFX 会直接抛异常）
        loadingOverlay.visibleProperty().bind(loading);
        loadingOverlay.managedProperty().bind(loading);
    }

    private void bindButtons() {
        btnAddAccount.setOnAction(event -> addAccount());
        btnRename.setOnAction(event -> renameAccount());
        btnAdjustBalance.setOnAction(event -> adjustBalance());
        btnDeactivate.setOnAction(event -> deactivate());
        btnActivate.setOnAction(event -> activate());
        btnDeleteAccount.setOnAction(event -> deleteAccount());

        var noSelection = selection.isNull();
        btnRename.disableProperty().bind(noSelection);
        btnAdjustBalance.disableProperty().bind(noSelection);
        btnDeleteAccount.disableProperty().bind(noSelection);
        btnDeactivate.disableProperty().bind(Bindings.createBooleanBinding(
                () -> selected() == null || !selected().active(), selection));
        btnActivate.disableProperty().bind(Bindings.createBooleanBinding(
                () -> selected() == null || selected().active(), selection));
    }

    private void bindSelection() {
        selection.addListener((observable, old, row) -> {
            refreshCardSelection();
            if (row == null) {
                detailViewModel.clear();
                deleteHintLabel.setText("");
                return;
            }
            listViewModel.select(row);
            try {
                detailViewModel.load(row.id());
                deleteHintLabel.setText(listViewModel.deleteDisabledReason(row.id())
                        .map(reason -> "删除按钮不可用：" + reason)
                        .orElse("该账户还没有被使用，可以删除。"));
            } catch (RuntimeException e) {
                UiErrors.show(window(), e);
            }
        });
    }

    private AccountListViewModel.AccountRow selected() {
        return selection.get();
    }

    // ================= 动作 =================

    private void addAccount() {
        try {
            if (!ensureRecentVerification()) {
                return;
            }
            AccountEditDialog dialog = new AccountEditDialog(window(), null);
            dialog.showAndWait().ifPresent(result -> {
                var services = AppContext.current().services();
                long id = services.familyFinanceService().createAccount(
                        services.securitySession().requireCurrent(), result.create(),
                        dialog.selectedVisibility());
                onShow();
                selectAccount(id);
                toast("已新增账户「" + result.name().strip() + "」");
            });
        } catch (RuntimeException e) {
            UiErrors.show(window(), e);
        }
    }

    /**
     * 新建账户会在服务层建立隐私归属（{@code accessControl.assign}），那里要求五分钟内验证过身份。
     * 界面必须先弹出验证，不能让用户填完表单后才看到“需要再次验证”的错误框。
     */
    private boolean ensureRecentVerification() {
        var services = AppContext.current().services();
        var current = services.securitySession().requireCurrent();
        if (!services.authenticationService().needsRecentVerification(current)) {
            return true;
        }
        var verified = com.billing.ui.security.MemberLoginDialog.reverify(window(), current);
        if (verified.isEmpty()) {
            return false;
        }
        services.securitySession().adoptReverified(verified.get());
        return true;
    }

    private void renameAccount() {
        AccountListViewModel.AccountRow row = selected();
        if (row == null) {
            return;
        }
        try {
            var services = AppContext.current().services();
            var account = services.familyFinanceService().account(
                    services.securitySession().requireCurrent(), row.id());
            new AccountEditDialog(window(), account).showAndWait().ifPresent(result -> {
                services.familyFinanceService().updateAccount(
                        services.securitySession().requireCurrent(), result.update());
                onShow();
                selectAccount(row.id());
                toast("已保存账户「" + result.name().strip() + "」");
            });
        } catch (RuntimeException e) {
            UiErrors.show(window(), e);
        }
    }

    private void adjustBalance() {
        AccountListViewModel.AccountRow row = selected();
        if (row == null) {
            return;
        }
        try {
            if (!ensureRecentVerification()) {
                return;
            }
            adjustViewModel.load(row.id());
            var dialog = new BalanceAdjustDialog(window(), adjustViewModel);
            dialog.showAndWait().ifPresent(message -> {
                onShow();
                selectAccount(row.id());
                toast(message);
            });
        } catch (RuntimeException e) {
            UiErrors.show(window(), e);
        }
    }

    private void deactivate() {
        AccountListViewModel.AccountRow row = selected();
        if (row == null) {
            return;
        }
        if (!ConfirmDialogs.confirmDangerous(window(), "停用账户",
                String.format("是否停用账户「%s」？", row.name()),
                "停用后它不能再用于新记账；历史账单、统计与账户详情都会完整保留。")) {
            return;
        }
        runAction(() -> listViewModel.deactivate(row.id()));
    }

    private void activate() {
        AccountListViewModel.AccountRow row = selected();
        if (row == null) {
            return;
        }
        runAction(() -> listViewModel.activate(row.id()));
    }

    private void deleteAccount() {
        AccountListViewModel.AccountRow row = selected();
        if (row == null) {
            return;
        }
        if (!ConfirmDialogs.confirmDangerous(window(), "删除账户",
                String.format("是否删除账户「%s」？", row.name()),
                "该账户没有任何账单且余额为 0。删除后无法恢复（但你仍可以从备份中找回）。")) {
            return;
        }
        runAction(() -> listViewModel.delete(row.id()));
    }

    /** 统一的动作执行：成功用 Toast 报喜，失败走统一错误出口（G-44/G-45）。 */
    private void runAction(java.util.function.Supplier<String> action) {
        try {
            toast(action.get());
            onShow();
        } catch (RuntimeException e) {
            UiErrors.show(window(), e);
        }
    }

    private void selectAccount(long accountId) {
        listViewModel.activeAccounts().stream()
                .filter(row -> row.id() == accountId)
                .findFirst()
                .ifPresent(selection::set);
    }

    private void toast(String message) {
        ToastCenter.show(message);
    }

    private javafx.stage.Window window() {
        return accountCards.getScene() == null ? null : accountCards.getScene().getWindow();
    }
}
