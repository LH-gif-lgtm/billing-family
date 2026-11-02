package com.billing.ui.recurring;

import com.billing.app.AppContext;
import com.billing.domain.Money;
import com.billing.ui.PageController;
import com.billing.ui.ToastCenter;
import com.billing.ui.control.EmptyState;
import com.billing.ui.control.ContentDrivenHeight;
import com.billing.ui.UiErrors;
import com.billing.ui.confirm.ConfirmDialogs;
import com.billing.ui.security.MemberLoginDialog;
import com.billing.ui.viewmodel.PendingViewModel;
import com.billing.ui.viewmodel.RecurringViewModel;
import java.time.LocalDate;
import java.util.Optional;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/**
 * 固定账单页控制器（P-15 规则列表 + P-17 待确认账单）。
 *
 * <p>两个页签合在一个菜单项下：左侧导航固定 12 项（docs/DESIGN.md §4），
 * 而"待确认账单"是固定账单的下一屏——把规则和它产生的草稿放在一起，
 * 用户改完规则就能立刻看到"这个月会冒出哪几笔"。
 *
 * <p>进入页面时会自动检查到期（生成草稿是幂等的，多进几次也不会重复），
 * 并把新生成的条数提示出来：用户看到"已生成 3 条待确认账单"才知道这里有东西要处理。
 */
public class RecurringController implements PageController {

    @FXML private VBox loadingOverlay;
    @FXML private Label summaryLabel;
    @FXML private Label recurringCountLabel;
    @FXML private Label activeRuleCountLabel;
    @FXML private Label pendingCountLabel;
    @FXML private Label nextDueLabel;
    @FXML private TabPane tabPane;
    @FXML private Tab tabRules;
    @FXML private Tab tabPending;
    @FXML private Label ruleHintLabel;
    @FXML private Label pendingNoticeLabel;
    @FXML private Label pendingSelectionLabel;

    @FXML private TableView<RecurringViewModel.RuleRow> ruleTable;
    @FXML private TableColumn<RecurringViewModel.RuleRow, String> colRuleName;
    @FXML private TableColumn<RecurringViewModel.RuleRow, String> colRuleType;
    @FXML private TableColumn<RecurringViewModel.RuleRow, String> colRuleAmount;
    @FXML private TableColumn<RecurringViewModel.RuleRow, String> colRuleAccount;
    @FXML private TableColumn<RecurringViewModel.RuleRow, String> colRuleCategory;
    @FXML private TableColumn<RecurringViewModel.RuleRow, String> colRuleFrequency;
    @FXML private TableColumn<RecurringViewModel.RuleRow, String> colRuleNextDue;
    @FXML private TableColumn<RecurringViewModel.RuleRow, String> colRuleStatus;
    @FXML private TableColumn<RecurringViewModel.RuleRow, String> colRuleDrafts;
    @FXML private Button btnAddRule;
    @FXML private Button btnEditRule;
    @FXML private Button btnPauseRule;
    @FXML private Button btnResumeRule;
    @FXML private Button btnEndRule;
    @FXML private Button btnDeleteRule;
    @FXML private Button btnGenerateNow;

    @FXML private TableView<PendingViewModel.PendingRow> pendingTable;
    @FXML private TableColumn<PendingViewModel.PendingRow, String> colPendingDue;
    @FXML private TableColumn<PendingViewModel.PendingRow, String> colPendingRule;
    @FXML private TableColumn<PendingViewModel.PendingRow, String> colPendingAmount;
    @FXML private TableColumn<PendingViewModel.PendingRow, String> colPendingAccount;
    @FXML private TableColumn<PendingViewModel.PendingRow, String> colPendingCategory;
    @FXML private TableColumn<PendingViewModel.PendingRow, String> colPendingMember;
    @FXML private TableColumn<PendingViewModel.PendingRow, String> colPendingOverdue;
    @FXML private Button btnConfirm;
    @FXML private Button btnConfirmModified;
    @FXML private Button btnSkip;
    @FXML private Button btnExpireOld;

    private final BooleanProperty loading = new SimpleBooleanProperty(false);
    private RecurringViewModel ruleViewModel;
    private PendingViewModel pendingViewModel;

    @FXML
    private void initialize() {
        AppContext context = AppContext.current();
        ruleViewModel = new RecurringViewModel(context.services().recurringService(),
                context.services().accountService(), context.services().categoryService(),
                context.services().memberService(), context.services().familyFinanceService(),
                context.services().securitySession());
        pendingViewModel = new PendingViewModel(context.services().recurringService(),
                context.services().familyFinanceService(), context.services().securitySession());

        initRuleTable();
        initPendingTable();

        summaryLabel.textProperty().bind(ruleViewModel.summaryTextProperty());
        pendingNoticeLabel.textProperty().bind(pendingViewModel.generateNoticeTextProperty());
        ruleHintLabel.setText(String.format("到期只生成「待确认账单」，确认后才入账——不会在你没看的时候改动余额。"
                + "每次最多生成 %d 期。", ruleViewModel.generateLimitPerRun()));
        loadingOverlay.visibleProperty().bind(loading);
        loadingOverlay.managedProperty().bind(loading);

        btnAddRule.setOnAction(event -> openEditor(null));
        btnEditRule.setOnAction(event -> {
            if (selectedRule() != null) {
                openEditor(selectedRule());
            }
        });
        btnPauseRule.setOnAction(event -> {
            RecurringViewModel.RuleRow row = selectedRule();
            if (row != null) {
                runAction(() -> ruleViewModel.pause(row.id()));
            }
        });
        btnResumeRule.setOnAction(event -> {
            RecurringViewModel.RuleRow row = selectedRule();
            if (row != null) {
                runAction(() -> ruleViewModel.resume(row.id()));
            }
        });
        btnEndRule.setOnAction(event -> endSelected());
        btnDeleteRule.setOnAction(event -> deleteSelected());
        btnGenerateNow.setOnAction(event -> runAction(ruleViewModel::generateNow));

        btnConfirm.setOnAction(event -> confirmSelected(false));
        btnConfirmModified.setOnAction(event -> confirmSelected(true));
        btnSkip.setOnAction(event -> skipSelected());
        btnExpireOld.setOnAction(event -> expireOld());

        var ruleSelection = ruleTable.getSelectionModel().selectedItemProperty();
        btnEditRule.disableProperty().bind(ruleSelection.isNull());
        btnPauseRule.disableProperty().bind(Bindings.createBooleanBinding(
                () -> selectedRule() == null || !selectedRule().canPause(), ruleSelection));
        btnResumeRule.disableProperty().bind(Bindings.createBooleanBinding(
                () -> selectedRule() == null || !selectedRule().canResume(), ruleSelection));
        btnEndRule.disableProperty().bind(Bindings.createBooleanBinding(
                () -> selectedRule() == null || selectedRule().ended(), ruleSelection));
        btnDeleteRule.disableProperty().bind(Bindings.createBooleanBinding(
                () -> selectedRule() == null || !selectedRule().canDelete(), ruleSelection));

        var pendingSelection = pendingTable.getSelectionModel().selectedItemProperty();
        pendingSelection.addListener((ignored, oldValue, newValue) -> updatePendingSelection());
        btnConfirm.disableProperty().bind(pendingSelection.isNull());
        btnConfirmModified.disableProperty().bind(pendingSelection.isNull());
        btnSkip.disableProperty().bind(pendingSelection.isNull());
    }

    @Override
    public void onShow() {
        loading.set(true);
        try {
            // 先刷新规则，再刷新待确认：待确认页会把"生成了几条"提示出来
            ruleViewModel.reload();
            pendingViewModel.reload();
            updatePendingTabTitle();
            updateOverview();
            updatePendingSelection();
        } catch (RuntimeException e) {
            UiErrors.show(window(), e);
        } finally {
            loading.set(false);
        }
    }

    private void initRuleTable() {
        ruleTable.setItems(ruleViewModel.rules());
        ContentDrivenHeight.bindTable(ruleTable, 7);
        colRuleName.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().name()));
        colRuleType.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().typeLabel()));
        colRuleAmount.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().amountText()));
        colRuleAccount.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().accountName()));
        colRuleCategory.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().categoryPath()));
        colRuleFrequency.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().frequencyText()));
        colRuleNextDue.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().nextDueText()));
        colRuleStatus.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().stateText()));
        colRuleStatus.setCellFactory(column -> new RuleStateCell());
        colRuleDrafts.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                data.getValue().draftCount() == 0 ? "—" : data.getValue().draftCount() + " 条"));
        ruleTable.setPlaceholder(EmptyState.forTable("recurring", "还没有固定账单",
                "房租、宽带、工资这类每月都要发生的账，设成固定账单后到期会自动生成待确认草稿。"));
    }

    private void initPendingTable() {
        pendingTable.setItems(pendingViewModel.rows());
        ContentDrivenHeight.bindTable(pendingTable, 7);
        colPendingDue.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().dueDateText()));
        colPendingRule.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().ruleName()));
        colPendingAmount.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().amountText()));
        colPendingAccount.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().accountName()));
        colPendingCategory.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().categoryPath()));
        colPendingMember.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().memberName()));
        colPendingOverdue.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().overdueText()));
        colPendingOverdue.setCellFactory(column -> new OverdueCell());
        pendingTable.setPlaceholder(EmptyState.forTable("check", "没有待确认的账单",
                "固定账单到期后只生成草稿、不会自动入账——有草稿时会出现在这里等你确认。"));
    }

    private RecurringViewModel.RuleRow selectedRule() {
        return ruleTable.getSelectionModel().getSelectedItem();
    }

    private PendingViewModel.PendingRow selectedPending() {
        return pendingTable.getSelectionModel().getSelectedItem();
    }

    private void openEditor(RecurringViewModel.RuleRow editing) {
        // 新建/修改规则会在服务层建立资源归属，要求五分钟内验证过身份。
        // 先验证再让用户填表，避免填完才看到“需要再次验证”的错误。
        if (!ensureRecentVerification()) {
            return;
        }
        RecurringEditDialog dialog = new RecurringEditDialog(window(), ruleViewModel, editing);
        while (true) {
            Optional<RecurringEditDialog.RuleInput> input = dialog.showAndWait();
            if (input.isEmpty()) {
                return;
            }
            RecurringEditDialog.RuleInput value = input.get();
            try {
                String message = value.ruleId() == null
                        ? ruleViewModel.create(value.name(), value.txnType(), value.amount(),
                                value.accountId(), value.categoryId(), value.memberId(),
                                value.frequency(), value.intervalCount(), value.startDate(),
                                value.endDate(), value.remark())
                        : ruleViewModel.update(value.ruleId(), value.name(), value.txnType(),
                                value.amount(), value.accountId(), value.categoryId(),
                                value.memberId(), value.frequency(), value.intervalCount(),
                                value.startDate(), value.endDate(), value.remark());
                ToastCenter.show(message);
                afterChange();
                return;
            } catch (RuntimeException e) {
                dialog.showError(UiErrors.userMessageOf(e));
            }
        }
    }

    private void endSelected() {
        RecurringViewModel.RuleRow row = selectedRule();
        if (row == null) {
            return;
        }
        if (ConfirmDialogs.confirmDangerous(window(), "结束固定账单",
                String.format("结束「%s」？", row.name()),
                "结束后不再生成新的待确认账单；已经生成的草稿与已入账的账单全部保留。", "结束")) {
            runAction(() -> ruleViewModel.end(row.id()));
        }
    }

    private void deleteSelected() {
        RecurringViewModel.RuleRow row = selectedRule();
        if (row == null) {
            return;
        }
        if (ConfirmDialogs.confirmDangerous(window(), "删除固定账单",
                String.format("删除「%s」？", row.name()),
                "只删除这条规则本身（它还没有生成过任何待确认账单）。此操作不可撤销。", "删除")) {
            runAction(() -> ruleViewModel.delete(row.id()));
        }
    }

    /**
     * 确认入账。{@code modify} 为 true 时先弹"改金额"对话框——水电费每月都不一样（BR-805）。
     */
    private void confirmSelected(boolean modify) {
        PendingViewModel.PendingRow row = selectedPending();
        if (row == null) {
            return;
        }
        Money amount = pendingViewModel.suggestedAmount(row.id());
        LocalDate date = pendingViewModel.suggestedDate(row.id());
        String remark = null;
        if (modify) {
            Optional<OccurrenceConfirmDialog.Input> input = new OccurrenceConfirmDialog(window(),
                    pendingViewModel.describe(row.id()), amount, date).showAndWait();
            if (input.isEmpty()) {
                return;
            }
            amount = input.get().amount();
            date = input.get().date();
            remark = input.get().remark();
        } else if (!ConfirmDialogs.confirm(window(), "确认固定账单入账",
                String.format("确认将「%s」按 %s 入账？", row.ruleName(), row.amountText()),
                String.format("到期日：%s%n账户：%s%n分类：%s%n%n确认后会生成真实账单并影响账户余额；同一草稿不能重复确认。",
                        row.dueDateText(), row.accountName(), row.categoryPath()))) {
            return;
        }
        Money finalAmount = amount;
        LocalDate finalDate = date;
        String finalRemark = remark;
        if (!ensureRecentVerification()) {
            return;
        }
        runAction(() -> pendingViewModel.confirm(row.id(), finalAmount, finalDate, finalRemark));
    }

    /**
     * 确认固定账单会创建真实账单并改变余额，因此沿用阶段二的五分钟二次验证规则。
     * 会话过期时直接在当前流程中再次验证，避免只显示“操作失败”而让用户无处继续。
     */
    private boolean ensureRecentVerification() {
        var services = AppContext.current().services();
        var current = services.securitySession().requireCurrent();
        if (!services.authenticationService().needsRecentVerification(current)) {
            return true;
        }
        var verified = MemberLoginDialog.reverify(window(), current);
        if (verified.isEmpty()) {
            return false;
        }
        services.securitySession().adoptReverified(verified.get());
        return true;
    }

    private void skipSelected() {
        PendingViewModel.PendingRow row = selectedPending();
        if (row == null) {
            return;
        }
        Optional<String> reason = ConfirmDialogs.promptText(window(), "跳过这次固定账单",
                String.format("%s 的「%s」不记账，请填原因", row.dueDateText(), row.ruleName()),
                "", input -> input == null || input.isBlank()
                        ? Optional.of("请填写跳过原因（例如：本月免租、已用其他方式记账）")
                        : Optional.empty(), "跳过");
        reason.ifPresent(text -> runAction(() -> pendingViewModel.skip(row.id(), text)));
    }

    private void expireOld() {
        if (!ConfirmDialogs.confirmDangerous(window(), "清理过期草稿",
                "把 90 天以前仍未处理的待确认账单标记为「已过期」？",
                "它们不会入账、也不再出现在这个列表里，但仍然保留在数据库中可查。", "清理")) {
            return;
        }
        runAction(() -> pendingViewModel.expireOld(90));
    }

    private void afterChange() {
        ruleViewModel.reload();
        pendingViewModel.reload();
        updatePendingTabTitle();
        updateOverview();
        updatePendingSelection();
    }

    private void updatePendingTabTitle() {
        int count = pendingViewModel.rows().size();
        tabPending.setText(count == 0 ? "待确认账单" : String.format("待确认账单（%d）", count));
    }

    private void updateOverview() {
        long active = ruleViewModel.rules().stream().filter(RecurringViewModel.RuleRow::active).count();
        recurringCountLabel.setText(ruleViewModel.rules().size() + " 条");
        activeRuleCountLabel.setText(active + " 条");
        pendingCountLabel.setText(pendingViewModel.rows().size() + " 笔");
        String next = ruleViewModel.rules().stream().filter(RecurringViewModel.RuleRow::active)
                .map(RecurringViewModel.RuleRow::nextDueText).sorted().findFirst().orElse("暂无");
        nextDueLabel.setText(next);
    }

    private void updatePendingSelection() {
        PendingViewModel.PendingRow row = selectedPending();
        if (row == null) {
            pendingSelectionLabel.setText("请选择一条待确认记录，核对金额、账户、分类和日期后再入账。");
            return;
        }
        pendingSelectionLabel.setText(String.format("已选择：%s · %s · %s · %s · %s",
                row.ruleName(), row.amountText(), row.accountName(), row.categoryPath(), row.dueDateText()));
    }

    private void runAction(java.util.function.Supplier<String> action) {
        try {
            String message = action.get();
            if (message != null && !message.isBlank()) {
                ToastCenter.show(message);
            }
            afterChange();
        } catch (RuntimeException e) {
            UiErrors.show(window(), e);
        }
    }

    private Window window() {
        return ruleTable.getScene() == null ? null : ruleTable.getScene().getWindow();
    }

    /** 状态列：已暂停 / 已结束的规则整格弱化（但文字仍然清晰可读）。 */
    private static final class RuleStateCell extends TableCell<RecurringViewModel.RuleRow, String> {

        @Override
        protected void updateItem(String text, boolean empty) {
            super.updateItem(text, empty);
            getStyleClass().remove("row-inactive");
            RecurringViewModel.RuleRow row = getTableRow() == null ? null : getTableRow().getItem();
            if (empty || text == null || row == null) {
                setText(null);
                return;
            }
            setText(text);
            if (!row.active()) {
                getStyleClass().add("row-inactive");
            }
        }
    }

    /** 逾期单元格标红（"逾期 3 天"是这个页面最需要被看到的信息之一）。 */
    private static final class OverdueCell extends TableCell<PendingViewModel.PendingRow, String> {

        @Override
        protected void updateItem(String text, boolean empty) {
            super.updateItem(text, empty);
            PendingViewModel.PendingRow row = getTableRow() == null ? null : getTableRow().getItem();
            if (empty || text == null || text.isBlank() || row == null) {
                setText(null);
                getStyleClass().remove("overdue-label");
                return;
            }
            setText(text);
            if (!getStyleClass().contains("overdue-label")) {
                getStyleClass().add("overdue-label");
            }
        }
    }
}
