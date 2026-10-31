package com.billing.ui.viewmodel;

import com.billing.domain.Account;
import com.billing.domain.AccountType;
import com.billing.domain.Money;
import com.billing.service.AccountService;
import com.billing.service.TransactionService;
import com.billing.service.FamilyFinanceService;
import com.billing.security.SecuritySession;
import java.util.List;
import java.util.Optional;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

/**
 * 账户列表页的视图模型（P-08）。
 *
 * <p>职责边界：本类只做"把 Service 的结果变成界面能直接绑定的数据"，以及"把界面动作转成 Service 调用"。
 * 它<b>不弹任何对话框、不碰 JavaFX 控件</b>——确认与错误提示由控制器负责。这样这一层可以在
 * 无界面环境下被测试，而"停用最后一个账户要拒绝""余额为 0 才能删"这类规则也就有了自动化验证。
 *
 * <p>每个动作方法返回一句"已发生什么"的中文提示，由控制器用 Toast 展示（G-44：不用弹窗报喜）。
 */
public final class AccountListViewModel {

    /** 列表行：字段已经是"可直接显示"的形式，避免控制器里出现格式化逻辑。 */
    public record AccountRow(long id, String name, String typeLabel, String icon, String balanceText,
                             long balanceMinor, String statusLabel, boolean active, String remark) {

        public String statusBadge() {
            return active ? "启用中" : "已停用";
        }
    }

    private final AccountService accountService;
    private final TransactionService transactionService;
    private final FamilyFinanceService familyFinance;
    private final SecuritySession session;

    private final ObservableList<AccountRow> activeAccounts = FXCollections.observableArrayList();
    private final ObservableList<AccountRow> inactiveAccounts = FXCollections.observableArrayList();
    private final ReadOnlyStringWrapper totalAssetsText = new ReadOnlyStringWrapper("¥0.00");
    private final ReadOnlyStringWrapper summaryText = new ReadOnlyStringWrapper("");
    private final ReadOnlyObjectWrapper<AccountRow> selected = new ReadOnlyObjectWrapper<>(null);

    public AccountListViewModel(AccountService accountService, TransactionService transactionService) {
        this.accountService = accountService;
        this.transactionService = transactionService;
        this.familyFinance = null;
        this.session = null;
    }

    public AccountListViewModel(AccountService accountService, TransactionService transactionService,
            FamilyFinanceService familyFinance, SecuritySession session) {
        this.accountService = accountService;
        this.transactionService = transactionService;
        this.familyFinance = familyFinance;
        this.session = session;
    }

    public ObservableList<AccountRow> activeAccounts() {
        return activeAccounts;
    }

    public ObservableList<AccountRow> inactiveAccounts() {
        return inactiveAccounts;
    }

    public ReadOnlyStringProperty totalAssetsTextProperty() {
        return totalAssetsText.getReadOnlyProperty();
    }

    public ReadOnlyStringProperty summaryTextProperty() {
        return summaryText.getReadOnlyProperty();
    }

    public ReadOnlyObjectProperty<AccountRow> selectedProperty() {
        return selected.getReadOnlyProperty();
    }

    public Optional<AccountRow> selected() {
        return Optional.ofNullable(selected.get());
    }

    public void select(AccountRow row) {
        selected.set(row);
    }

    /** 重新加载账户列表与总资产。 */
    public void reload() {
        List<Account> all = familyFinance == null ? accountService.list()
                : familyFinance.accounts(session.requireCurrent(), false);
        activeAccounts.setAll(all.stream().filter(Account::isActive).map(this::toRow).toList());
        inactiveAccounts.setAll(all.stream().filter(account -> !account.isActive()).map(this::toRow).toList());
        Money total = familyFinance == null ? accountService.totalAssets()
                : familyFinance.visibleAssets(session.requireCurrent());
        totalAssetsText.set("总资产 " + total.format());
        summaryText.set(String.format("共 %d 个账户（启用 %d、停用 %d）",
                all.size(), activeAccounts.size(), inactiveAccounts.size()));

        // 选中项已不存在（被删除）时清空选择，避免详情区显示陈旧数据
        if (selected.get() != null && all.stream().noneMatch(a -> a.id().equals(selected.get().id()))) {
            selected.set(null);
        }
    }

    /** 停用账户；返回给用户看的提示。 */
    public String deactivate(long accountId) {
        Account account = familyFinance == null ? accountService.require(accountId)
                : familyFinance.account(session.requireCurrent(), accountId);
        if (familyFinance == null) accountService.deactivate(null, accountId);
        else familyFinance.setAccountActive(session.requireCurrent(), accountId, false);
        reload();
        return "已停用账户「" + account.name() + "」，历史记录仍然保留";
    }

    /** 重新启用账户。 */
    public String activate(long accountId) {
        Account account = familyFinance == null ? accountService.require(accountId)
                : familyFinance.account(session.requireCurrent(), accountId);
        if (familyFinance == null) accountService.activate(null, accountId);
        else familyFinance.setAccountActive(session.requireCurrent(), accountId, true);
        reload();
        return "已启用账户「" + account.name() + "」";
    }

    /** 删除空账户（有账单或余额不为 0 时由 Service 拒绝，并给出出路）。 */
    public String delete(long accountId) {
        Account account = familyFinance == null ? accountService.require(accountId)
                : familyFinance.account(session.requireCurrent(), accountId);
        if (familyFinance == null) accountService.deleteIfEmpty(null, accountId);
        else familyFinance.deleteEmptyAccount(session.requireCurrent(), accountId);
        reload();
        return "已删除空账户「" + account.name() + "」";
    }

    /** 该账户是否可以被删除（用于界面禁用按钮并给出原因，而不是让用户点了才被拒）。 */
    public Optional<String> deleteDisabledReason(long accountId) {
        Account account = familyFinance == null ? accountService.require(accountId)
                : familyFinance.account(session.requireCurrent(), accountId);
        var query = com.billing.domain.TxnQuery.builder().accountId(accountId).pageSize(1).build();
        long references = familyFinance == null ? transactionService.search(query).totalCount()
                : familyFinance.transactions(session.requireCurrent(), query).totalCount();
        if (references > 0) {
            return Optional.of(String.format("该账户已被 %d 笔账单使用，只能停用不能删除", references));
        }
        if (!account.balanceMinor().isZero()) {
            return Optional.of("余额不为 0，只能停用不能删除");
        }
        if (!account.initialBalanceMinor().isZero()) {
            return Optional.of("初始余额不为 0，只能停用不能删除");
        }
        return Optional.empty();
    }

    private AccountRow toRow(Account account) {
        return new AccountRow(account.id(), account.name(), account.type().label(),
                iconOf(account.type()), account.balanceMinor().format(),
                account.balanceMinor().toMinor(), account.status().label(), account.isActive(),
                account.remark());
    }

    private static String iconOf(AccountType type) {
        return switch (type) {
            case CASH -> "💵";
            case BANK_CARD -> "🏦";
            case WECHAT -> "💬";
            case ALIPAY -> "📱";
            case OTHER -> "📦";
        };
    }
}
