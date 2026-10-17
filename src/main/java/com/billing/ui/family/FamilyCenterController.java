package com.billing.ui.family;

import com.billing.app.AppContext;
import com.billing.domain.BudgetPeriod;
import com.billing.domain.DataVisibility;
import com.billing.domain.FamilyRole;
import com.billing.domain.Money;
import com.billing.domain.SavingsGoal;
import com.billing.domain.SecuredResourceType;
import com.billing.domain.UserIdentity;
import com.billing.repository.FamilySecurityRepository;
import com.billing.security.AccessContext;
import com.billing.ui.PageController;
import com.billing.ui.ToastCenter;
import com.billing.ui.UiErrors;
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
import javafx.scene.control.ListView;
import javafx.scene.control.TextInputDialog;
import javafx.stage.Window;

/** Real-service JavaFX surface for phase-two family collaboration. */
public final class FamilyCenterController implements PageController {
    @FXML private Label identityLabel;
    @FXML private Label memberCountLabel;
    @FXML private Label accountCountLabel;
    @FXML private Label privacyCountLabel;
    @FXML private ListView<String> identityList;
    @FXML private ListView<String> accountList;
    @FXML private ComboBox<String> accountVisibility;
    @FXML private ComboBox<String> resourceChoice;
    @FXML private ComboBox<String> granteeChoice;
    @FXML private ListView<String> grantList;
    @FXML private ListView<String> budgetList;
    @FXML private ListView<String> goalList;
    @FXML private Button addMemberButton;
    @FXML private Button changeRoleButton;
    @FXML private Button deactivateButton;
    @FXML private Button saveVisibilityButton;
    @FXML private Button grantButton;
    @FXML private Button revokeButton;

    private List<UserIdentity> identities = List.of();
    private List<com.billing.domain.Account> accounts = List.of();
    private List<ResourceChoice> resources = List.of();
    private List<FamilySecurityRepository.PrivacyGrantRow> grants = List.of();
    private boolean currentAdmin;
    private boolean currentCanWrite;

    @FXML private void initialize() {
        accountVisibility.getItems().setAll("家庭公开", "个人公开", "个人隐私");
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
                return name + "  ·  " + roleLabel(identity.role()) + "  ·  " + identity.status().name();
            }).toList());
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
            goalList.getItems().setAll(goals.stream().map(goal -> goal.name() + "  ·  "
                    + goal.saved().format() + " / " + goal.target().format()).toList());

            List<ResourceChoice> choices = new ArrayList<>();
            accounts.forEach(account -> choices.add(new ResourceChoice(SecuredResourceType.ACCOUNT,
                    account.id(), "账户 · " + account.name())));
            budgets.forEach(budget -> choices.add(new ResourceChoice(SecuredResourceType.BUDGET,
                    budget.id(), "预算 · " + budget.amount().format())));
            goals.forEach(goal -> choices.add(new ResourceChoice(SecuredResourceType.SAVINGS_GOAL,
                    goal.id(), "目标 · " + goal.name())));
            resources = choices;
            resourceChoice.getItems().setAll(resources.stream().map(ResourceChoice::label).toList());
            granteeChoice.getItems().setAll(identities.stream()
                    .filter(identity -> identity.id() != actor.identityId())
                    .map(identity -> displayName(identity) + " · " + identity.id()).toList());
            grants = services.familyCollaborationService().grantsOwnedBy(actor);
            privacyCountLabel.setText(grants.size() + " 项授权");
            grantList.getItems().setAll(grants.stream().map(grant -> grant.granteeName() + " 可查看 "
                    + grant.resourceType().name() + " #" + grant.resourceId()).toList());
            updateActionState();
        } catch (RuntimeException e) { UiErrors.show(window(), e); }
    }

    private void updateActionState() {
        boolean identitySelected = identityList.getSelectionModel().getSelectedIndex() >= 0;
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
    }

    @FXML private void onAddMember() {
        TextInputDialog name = new TextInputDialog();
        name.initOwner(window()); name.setTitle("新增家庭成员"); name.setHeaderText("创建成员和本地登录身份");
        name.setContentText("成员名称");
        Optional<String> value = name.showAndWait();
        if (value.isEmpty() || value.get().isBlank()) return;
        ChoiceDialog<FamilyRole> role = new ChoiceDialog<>(FamilyRole.MEMBER, FamilyRole.values());
        role.initOwner(window()); role.setTitle("选择角色"); role.setHeaderText("新成员首次登录时设置 PIN");
        role.showAndWait().ifPresent(selected -> sensitive(actor ->
                AppContext.current().services().familyCollaborationService()
                        .createMember(actor, value.get().strip(), selected), "成员已创建"));
    }

    @FXML private void onChangeRole() {
        int index = identityList.getSelectionModel().getSelectedIndex();
        if (index < 0) return;
        UserIdentity selected = identities.get(index);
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
        UserIdentity selected = identities.get(index);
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
        sensitive(actor -> AppContext.current().services().familyCollaborationService()
                .grant(actor, grantee.id(), resource.type(), resource.id()), "隐私授权已生效");
    }

    @FXML private void onRevoke() {
        int index = grantList.getSelectionModel().getSelectedIndex();
        if (index < 0) return;
        long grantId = grants.get(index).id();
        sensitive(actor -> { AppContext.current().services().familyCollaborationService()
                .revoke(actor, grantId); return grantId; }, "授权已撤销，后续查询立即失效");
    }

    @FXML private void onAddBudget() {
        TextInputDialog dialog = new TextInputDialog();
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
        name.initOwner(window()); name.setTitle("新增储蓄目标"); name.setContentText("目标名称");
        Optional<String> goalName = name.showAndWait();
        if (goalName.isEmpty() || goalName.get().isBlank()) return;
        TextInputDialog amount = new TextInputDialog();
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
        return AppContext.current().services().members().findById(identity.memberId())
                .map(com.billing.domain.Member::name).orElse("成员 " + identity.memberId());
    }
    private static String roleLabel(FamilyRole role) {
        return switch (role) { case ADMIN -> "家庭管理员"; case MEMBER -> "普通成员"; case GUEST -> "访客"; };
    }
    private static DataVisibility visibility(String label) {
        return switch (label) { case "家庭公开" -> DataVisibility.FAMILY;
            case "个人公开" -> DataVisibility.PERSONAL_SHARED; default -> DataVisibility.PRIVATE; };
    }
    private Window window() { return identityList.getScene() == null ? null : identityList.getScene().getWindow(); }
    private record ResourceChoice(SecuredResourceType type, long id, String label) { }
}
