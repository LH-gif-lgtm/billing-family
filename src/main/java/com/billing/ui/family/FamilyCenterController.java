package com.billing.ui.family;

import com.billing.app.AppContext;
import com.billing.domain.BudgetPeriod;
import com.billing.domain.DataVisibility;
import com.billing.domain.FamilyRole;
import com.billing.domain.Money;
import com.billing.domain.SavingsGoal;
import com.billing.domain.SecuredResourceType;
import com.billing.domain.TxnQuery;
import com.billing.domain.UserIdentity;
import com.billing.repository.FamilySecurityRepository;
import com.billing.security.AccessContext;
import com.billing.ui.PageController;
import com.billing.ui.ToastCenter;
import com.billing.ui.UiErrors;
import com.billing.ui.confirm.ConfirmDialogs;
import com.billing.ui.control.ContentDrivenHeight;
import com.billing.ui.security.MemberLoginDialog;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TextInputDialog;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/** Real-service JavaFX surface for phase-two family collaboration. */
public final class FamilyCenterController implements PageController {
    @FXML private Label identityLabel;
    @FXML private Label memberCountLabel;
    @FXML private Label accountCountLabel;
    @FXML private Label privacyCountLabel;
    @FXML private ListView<MemberRow> identityList;
    @FXML private ListView<String> accountList;
    @FXML private ComboBox<String> accountVisibility;
    @FXML private ComboBox<String> resourceChoice;
    @FXML private ComboBox<String> granteeChoice;
    @FXML private ListView<GrantRow> grantList;
    @FXML private Label memberSelectionHint;
    @FXML private ListView<String> budgetList;
    @FXML private ListView<SavingsGoal> goalList;
    @FXML private Label goalCountLabel;
    @FXML private Label goalTargetLabel;
    @FXML private Label goalSavedLabel;
    @FXML private Button addMemberButton;
    @FXML private Button changeRoleButton;
    @FXML private Button deactivateButton;
    @FXML private Button saveVisibilityButton;
    @FXML private Button grantButton;
    @FXML private Button revokeButton;
    @FXML private Button addBudgetButton;
    @FXML private Button addGoalButton;

    private List<UserIdentity> identities = List.of();
    private List<com.billing.domain.Account> accounts = List.of();
    private List<ResourceChoice> resources = List.of();
    private List<FamilySecurityRepository.PrivacyGrantRow> grants = List.of();
    private boolean currentAdmin;
    private boolean currentCanWrite;

    @FXML private void initialize() {
        accountVisibility.getItems().setAll("家庭公开", "个人公开", "个人隐私");
        identityList.setCellFactory(ignored -> memberCell());
        grantList.setCellFactory(ignored -> grantCell());
        goalList.setCellFactory(ignored -> goalCell());
        ContentDrivenHeight.bindList(budgetList, 3);
        identityList.getSelectionModel().selectedIndexProperty().addListener(
                (ignored, oldValue, newValue) -> updateActionState());
        accountList.getSelectionModel().selectedIndexProperty().addListener(
                (ignored, oldValue, newValue) -> updateActionState());
        accountVisibility.valueProperty().addListener(
                (ignored, oldValue, newValue) -> updateActionState());
        resourceChoice.getSelectionModel().selectedIndexProperty().addListener(
                (ignored, oldValue, newValue) -> updateActionState());
        granteeChoice.getSelectionModel().selectedIndexProperty().addListener(
                (ignored, oldValue, newValue) -> updateActionState());
        grantList.getSelectionModel().selectedIndexProperty().addListener(
                (ignored, oldValue, newValue) -> updateActionState());
    }

    @Override public void onShow() { reload(); }
    @FXML private void onRefresh() { reload(); }

    private void reload() {
        try {
            var services = AppContext.current().services();
            AccessContext actor = services.securitySession().requireCurrent();
            String memberName = services.members().findById(actor.memberId())
                    .map(com.billing.domain.Member::name).orElse("成员 " + actor.memberId());
            identityLabel.setText(memberName + " · " + roleLabel(actor.role()));
            identities = services.familyCollaborationService().identities(actor);
            memberCountLabel.setText(identities.size() + " 位");
            identityList.getItems().setAll(identities.stream().map(identity -> {
                String name = services.members().findById(identity.memberId())
                        .map(com.billing.domain.Member::name).orElse("成员 " + identity.memberId());
                return new MemberRow(identity, name);
            }).toList());
            identityList.setPrefHeight(Math.min(228, Math.max(76, identities.size() * 58 + 8)));
            currentAdmin = actor.role() == FamilyRole.ADMIN;
            currentCanWrite = actor.role().canWrite();

            accounts = services.familyFinanceService().accounts(actor, false);
            accountCountLabel.setText(accounts.size() + " 个");
            accountList.getItems().setAll(accounts.stream()
                    .map(account -> account.name() + "  ·  " + account.balanceMinor().format()).toList());

            String key = BudgetPeriod.MONTH.keyOf(LocalDate.now());
            var budgets = services.familyFinanceService().budgets(actor, BudgetPeriod.MONTH, key);
            budgetList.getItems().setAll(budgets.stream()
                    .map(budget -> (budget.categoryId() == null ? "本月总预算" : "分类预算")
                            + "  ·  " + budget.amount().format()).toList());
            List<SavingsGoal> goals = services.familyFinanceService().savingsGoals(actor);
            goalList.getItems().setAll(goals);
            goalList.setPrefHeight(Math.min(420, Math.max(156, goals.size() * 128 + 12)));
            goalCountLabel.setText(goals.size() + " 项");
            goalTargetLabel.setText(Money.ofMinor(goals.stream()
                    .mapToLong(goal -> goal.target().toMinor()).sum()).format());
            goalSavedLabel.setText(Money.ofMinor(goals.stream()
                    .mapToLong(goal -> goal.saved().toMinor()).sum()).format());

            List<ResourceChoice> choices = new ArrayList<>();
            accounts.forEach(account -> choices.add(new ResourceChoice(SecuredResourceType.ACCOUNT,
                    account.id(), "账户 · " + account.name())));
            budgets.forEach(budget -> choices.add(new ResourceChoice(SecuredResourceType.BUDGET,
                    budget.id(), "预算 · " + budget.amount().format())));
            goals.forEach(goal -> choices.add(new ResourceChoice(SecuredResourceType.SAVINGS_GOAL,
                    goal.id(), "目标 · " + goal.name())));
            // 账单级授权入口：只列出当前成员自己拥有且为 PRIVATE 的账单。
            // 别人 PRIVATE 的账单在这里根本不可见；FAMILY/PERSONAL_SHARED 无需额外授权。
            var ownTxns = services.familyFinanceService().transactions(actor,
                    TxnQuery.builder().includeVoided(false).pageSize(200).build());
            for (var txnView : ownTxns.items()) {
                var access = services.familySecurity().access(SecuredResourceType.TXN,
                        txnView.txn().id());
                if (access.isEmpty() || access.get().ownerMemberId() != actor.memberId()
                        || access.get().visibility() != DataVisibility.PRIVATE) {
                    continue;
                }
                String remark = txnView.txn().remark();
                String label = "账单 · " + txnView.txn().txnTime().toLocalDate() + " · "
                        + txnView.txn().amountMinor().format()
                        + (remark == null || remark.isBlank() ? "" : " · " + remark);
                choices.add(new ResourceChoice(SecuredResourceType.TXN, txnView.txn().id(), label));
            }
            resources = choices;
            resourceChoice.getItems().setAll(resources.stream().map(ResourceChoice::label).toList());
            granteeChoice.getItems().setAll(identities.stream()
                    .filter(identity -> identity.id() != actor.identityId())
                    .map(identity -> displayName(identity) + " · " + identity.id()).toList());
            grants = services.familyCollaborationService().grantsOwnedBy(actor);
            privacyCountLabel.setText(grants.size() + " 项授权");
            String ownerName = memberName(actor.memberId());
            grantList.getItems().setAll(grants.stream().map(grant -> new GrantRow(grant, ownerName,
                    resourceLabel(grant.resourceType(), grant.resourceId()))).toList());
            grantList.setPrefHeight(Math.min(220, Math.max(82, grants.size() * 68 + 8)));
            updateActionState();
        } catch (RuntimeException e) { UiErrors.show(window(), e); }
    }

    private void updateActionState() {
        boolean identitySelected = identityList.getSelectionModel().getSelectedIndex() >= 0;
        memberSelectionHint.setText(identitySelected
                ? "已选择：" + identityList.getSelectionModel().getSelectedItem().name()
                : "请先选择一名成员，再调整角色或停用登录");
        addMemberButton.setDisable(!currentAdmin);
        changeRoleButton.setDisable(!currentAdmin || !identitySelected);
        deactivateButton.setDisable(!currentAdmin || !identitySelected);
        saveVisibilityButton.setDisable(!currentCanWrite
                || accountList.getSelectionModel().getSelectedIndex() < 0
                || accountVisibility.getValue() == null);
        grantButton.setDisable(!currentCanWrite
                || resourceChoice.getSelectionModel().getSelectedIndex() < 0
                || granteeChoice.getSelectionModel().getSelectedIndex() < 0);
        revokeButton.setDisable(!currentCanWrite
                || grantList.getSelectionModel().getSelectedIndex() < 0);
        addBudgetButton.setDisable(!currentCanWrite);
        addGoalButton.setDisable(!currentCanWrite);
    }

    @FXML private void onAddMember() {
        TextInputDialog name = new TextInputDialog();
        com.billing.ui.shell.ThemeManager.applyDialogSize(name.getDialogPane(), 620, 220);
        name.initOwner(window()); name.setTitle("新增家庭成员"); name.setHeaderText("创建成员和本地登录身份");
        name.setContentText("成员名称");
        Optional<String> value = name.showAndWait();
        if (value.isEmpty() || value.get().isBlank()) return;
        ChoiceDialog<FamilyRole> role = new ChoiceDialog<>(FamilyRole.MEMBER, FamilyRole.values());
        com.billing.ui.shell.ThemeManager.applyDialogSize(role.getDialogPane(), 620, 240);
        role.initOwner(window()); role.setTitle("选择角色"); role.setHeaderText("新成员首次登录时设置 PIN");
        role.showAndWait().ifPresent(selected -> sensitive(actor ->
                AppContext.current().services().familyCollaborationService()
                        .createMember(actor, value.get().strip(), selected), "成员已创建"));
    }

    @FXML private void onChangeRole() {
        int index = identityList.getSelectionModel().getSelectedIndex();
        if (index < 0) return;
        UserIdentity selected = identityList.getItems().get(index).identity();
        ChoiceDialog<FamilyRole> dialog = new ChoiceDialog<>(selected.role(), FamilyRole.values());
        dialog.initOwner(window()); dialog.setTitle("修改成员角色");
        dialog.showAndWait().ifPresent(role -> sensitive(actor -> {
            AppContext.current().services().familyCollaborationService()
                    .changeRole(actor, selected.id(), role); return selected.id();
        }, "角色已更新"));
    }

    @FXML private void onDeactivate() {
        int index = identityList.getSelectionModel().getSelectedIndex();
        if (index < 0) return;
        MemberRow row = identityList.getItems().get(index);
        UserIdentity selected = row.identity();
        if (!ConfirmDialogs.confirmDangerous(window(), "停用成员登录",
                "确定停用“" + row.name() + "”的本地登录？",
                "该成员现有会话会立即失效，但历史账单、账户归属和审计记录会完整保留。",
                "停用登录")) return;
        sensitive(actor -> { AppContext.current().services().familyCollaborationService()
                .deactivate(actor, selected.id()); return selected.id(); }, "成员登录已停用，历史归属保留");
    }

    @FXML private void onChangeAccountVisibility() {
        int index = accountList.getSelectionModel().getSelectedIndex();
        if (index < 0 || accountVisibility.getValue() == null) return;
        var account = accounts.get(index);
        DataVisibility visibility = visibility(accountVisibility.getValue());
        sensitive(actor -> { AppContext.current().services().familyFinanceService()
                .changeVisibility(actor, SecuredResourceType.ACCOUNT, account.id(), visibility);
            return account.id(); }, "账户可见性已更新");
    }

    @FXML private void onGrant() {
        int resourceIndex = resourceChoice.getSelectionModel().getSelectedIndex();
        int granteeIndex = granteeChoice.getSelectionModel().getSelectedIndex();
        if (resourceIndex < 0 || granteeIndex < 0) return;
        AccessContext current = AppContext.current().services().securitySession().requireCurrent();
        List<UserIdentity> candidates = identities.stream()
                .filter(identity -> identity.id() != current.identityId()).toList();
        ResourceChoice resource = resources.get(resourceIndex);
        UserIdentity grantee = candidates.get(granteeIndex);
        sensitive(actor -> {
            long id = AppContext.current().services().familyCollaborationService()
                    .grant(actor, grantee.id(), resource.type(), resource.id());
            AppContext.current().services().securitySession().notifyPermissionsChanged();
            return id;
        }, "隐私授权已生效");
    }

    @FXML private void onRevoke() {
        int index = grantList.getSelectionModel().getSelectedIndex();
        if (index < 0) return;
        GrantRow row = grantList.getItems().get(index);
        if (!ConfirmDialogs.confirmDangerous(window(), "撤销隐私授权",
                "撤销“" + row.grant().granteeName() + "”对“" + row.resourceLabel() + "”的查看权限？",
                "撤销并验证身份后，对方将立即无法在列表、统计和报表中查看该资源。",
                "撤销授权")) return;
        long grantId = row.grant().id();
        sensitive(actor -> {
            AppContext.current().services().familyCollaborationService().revoke(actor, grantId);
            AppContext.current().services().securitySession().notifyPermissionsChanged();
            return grantId;
        }, "授权已撤销，后续查询立即失效");
    }

    @FXML private void onAddBudget() {
        TextInputDialog dialog = new TextInputDialog();
        com.billing.ui.shell.ThemeManager.applyDialogSize(dialog.getDialogPane(), 620, 220);
        dialog.initOwner(window()); dialog.setTitle("新增本月总预算"); dialog.setContentText("预算金额（元）");
        dialog.showAndWait().ifPresent(text -> run(() -> {
            var services = AppContext.current().services();
            AccessContext actor = services.securitySession().requireCurrent();
            services.familyFinanceService().saveBudget(actor, BudgetPeriod.MONTH,
                    BudgetPeriod.MONTH.keyOf(LocalDate.now()), null, Money.parse(text), 80, 100, 120,
                    null, DataVisibility.PRIVATE);
        }, "本月个人预算已保存"));
    }

    @FXML private void onAddGoal() {
        TextInputDialog name = new TextInputDialog();
        com.billing.ui.shell.ThemeManager.applyDialogSize(name.getDialogPane(), 620, 220);
        name.initOwner(window()); name.setTitle("新增储蓄目标"); name.setContentText("目标名称");
        Optional<String> goalName = name.showAndWait();
        if (goalName.isEmpty() || goalName.get().isBlank()) return;
        TextInputDialog amount = new TextInputDialog();
        com.billing.ui.shell.ThemeManager.applyDialogSize(amount.getDialogPane(), 620, 220);
        amount.initOwner(window()); amount.setTitle("目标金额"); amount.setContentText("金额（元）");
        amount.showAndWait().ifPresent(text -> run(() -> {
            var services = AppContext.current().services();
            services.familyFinanceService().createSavingsGoal(services.securitySession().requireCurrent(),
                    goalName.get().strip(), Money.parse(text), Money.ZERO, null, DataVisibility.PRIVATE);
        }, "储蓄目标已创建"));
    }

    private void sensitive(java.util.function.Function<AccessContext, ?> action, String message) {
        AccessContext current = AppContext.current().services().securitySession().requireCurrent();
        MemberLoginDialog.reverify(window(), current).ifPresent(verified -> {
            AppContext.current().services().securitySession().adoptReverified(verified);
            run(() -> action.apply(verified), message);
        });
    }

    private void run(Runnable action, String message) {
        try { action.run(); ToastCenter.show(message); reload(); }
        catch (RuntimeException e) { UiErrors.show(window(), e); }
    }

    private String displayName(UserIdentity identity) {
        return memberName(identity.memberId());
    }
    private String memberName(long memberId) {
        return AppContext.current().services().members().findById(memberId)
                .map(com.billing.domain.Member::name).orElse("成员 " + memberId);
    }

    private String resourceLabel(SecuredResourceType type, long id) {
        return resources.stream().filter(resource -> resource.type() == type && resource.id() == id)
                .map(ResourceChoice::label).findFirst()
                .orElseGet(() -> resourceTypeLabel(type) + "（当前名称不可用）");
    }

    private ListCell<MemberRow> memberCell() {
        return new ListCell<>() {
            @Override protected void updateItem(MemberRow row, boolean empty) {
                super.updateItem(row, empty);
                if (empty || row == null) { setText(null); setGraphic(null); return; }
                Label name = new Label(row.name());
                name.getStyleClass().add("member-row-name");
                Label role = new Label(roleLabel(row.identity().role()));
                role.getStyleClass().addAll("member-row-role", "member-role-" + row.identity().role().name().toLowerCase());
                Label state = new Label(statusLabel(row.identity().status()));
                state.getStyleClass().addAll("member-row-status",
                        row.identity().status() == com.billing.domain.IdentityStatus.INACTIVE
                                ? "member-status-inactive" : "member-status-active");
                Region spacer = new Region();
                HBox.setHgrow(spacer, Priority.ALWAYS);
                HBox meta = new HBox(8, role, spacer, state);
                meta.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
                VBox content = new VBox(4, name, meta);
                content.getStyleClass().add("member-row-content");
                setText(null); setGraphic(content);
            }
        };
    }

    private ListCell<GrantRow> grantCell() {
        return new ListCell<>() {
            @Override protected void updateItem(GrantRow row, boolean empty) {
                super.updateItem(row, empty);
                if (empty || row == null) { setText(null); setGraphic(null); return; }
                Label resource = new Label(row.resourceLabel());
                resource.getStyleClass().add("grant-row-resource");
                Label parties = new Label("授权人：" + row.ownerName() + "   →   被授权成员："
                        + row.grant().granteeName());
                parties.getStyleClass().add("grant-row-parties");
                Label scope = new Label("授权范围：仅查看此资源");
                scope.getStyleClass().add("grant-row-scope");
                VBox content = new VBox(3, resource, parties, scope);
                content.getStyleClass().add("grant-row-content");
                setText(null); setGraphic(content);
            }
        };
    }

    /** 储蓄目标只展示既有记录进度；这里的金额不代表已发生账户转账或资金冻结。 */
    private ListCell<SavingsGoal> goalCell() {
        return new ListCell<>() {
            @Override protected void updateItem(SavingsGoal goal, boolean empty) {
                super.updateItem(goal, empty);
                if (empty || goal == null) { setText(null); setGraphic(null); return; }
                Label name = new Label(goal.name());
                name.getStyleClass().add("savings-goal-name");
                Label status = new Label(savingsStatusLabel(goal));
                status.getStyleClass().addAll("status-pill", "savings-goal-status");
                Region spacer = new Region();
                HBox.setHgrow(spacer, Priority.ALWAYS);
                HBox top = new HBox(8, name, spacer, status);
                top.setAlignment(javafx.geometry.Pos.CENTER_LEFT);

                int percent = Money.sharePercent(goal.saved(), goal.target());
                ProgressBar progress = new ProgressBar(Math.min(1.0, percent * 0.01));
                progress.setMaxWidth(Double.MAX_VALUE);
                HBox.setHgrow(progress, Priority.ALWAYS);
                Label percentLabel = new Label(percent + "%");
                percentLabel.getStyleClass().add("savings-goal-percent");
                HBox progressRow = new HBox(10, progress, percentLabel);
                progressRow.setAlignment(javafx.geometry.Pos.CENTER_LEFT);

                Label savedCaption = new Label("已记录进度");
                savedCaption.getStyleClass().add("savings-goal-amount-caption");
                Label savedAmount = new Label(goal.saved().format());
                savedAmount.getStyleClass().addAll("savings-goal-amount", "savings-goal-saved-amount");
                Label targetCaption = new Label("目标金额");
                targetCaption.getStyleClass().add("savings-goal-amount-caption");
                Label targetAmount = new Label(goal.target().format());
                targetAmount.getStyleClass().addAll("savings-goal-amount", "savings-goal-target-amount");
                HBox amount = new HBox(8, savedCaption, savedAmount, new Label("/"), targetCaption, targetAmount);
                amount.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
                amount.getStyleClass().add("savings-goal-amount-row");
                String targetDate = goal.targetDate() == null ? "未设置目标日期"
                        : "目标日期 " + goal.targetDate();
                Label meta = new Label(visibilityLabel(goal.visibility()) + "  ·  " + targetDate);
                meta.getStyleClass().add("savings-goal-meta");
                VBox content = new VBox(6, top, amount, progressRow, meta);
                content.getStyleClass().add("savings-goal-card");
                setText(null); setGraphic(content);
            }
        };
    }

    private static String savingsStatusLabel(SavingsGoal goal) {
        return switch (goal.status()) {
            case ACTIVE -> "进行中";
            case COMPLETED -> "已完成";
            case INACTIVE -> "已停用";
        };
    }

    private static String visibilityLabel(DataVisibility visibility) {
        return switch (visibility) {
            case FAMILY -> "家庭目标";
            case PERSONAL_SHARED -> "个人公开目标";
            case PRIVATE -> "个人隐私目标";
        };
    }
    private static String roleLabel(FamilyRole role) {
        return switch (role) { case ADMIN -> "家庭管理员"; case MEMBER -> "普通成员"; case GUEST -> "访客"; };
    }
    private static String statusLabel(com.billing.domain.IdentityStatus status) {
        return switch (status) { case PENDING -> "待首次设置"; case ACTIVE -> "已启用"; case INACTIVE -> "已停用"; };
    }
    private static String resourceTypeLabel(SecuredResourceType type) {
        return switch (type) {
            case ACCOUNT -> "账户";
            case TXN -> "账单";
            case BUDGET -> "预算";
            case RECURRING_RULE -> "固定账单";
            case SAVINGS_GOAL -> "储蓄目标";
        };
    }
    private static DataVisibility visibility(String label) {
        return switch (label) { case "家庭公开" -> DataVisibility.FAMILY;
            case "个人公开" -> DataVisibility.PERSONAL_SHARED; default -> DataVisibility.PRIVATE; };
    }
    private Window window() { return identityList.getScene() == null ? null : identityList.getScene().getWindow(); }
    private record ResourceChoice(SecuredResourceType type, long id, String label) { }
    private record MemberRow(UserIdentity identity, String name) { }
    private record GrantRow(FamilySecurityRepository.PrivacyGrantRow grant, String ownerName,
                            String resourceLabel) { }
}
