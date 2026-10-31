package com.billing.ui.viewmodel;

import com.billing.domain.Account;
import com.billing.domain.Money;
import com.billing.service.AccountService;
import com.billing.service.SaveOutcome;
import com.billing.service.TransactionService;
import com.billing.service.FamilyFinanceService;
import com.billing.security.SecuritySession;
import com.billing.ui.control.MoneyInput;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

/**
 * 余额调整对话框的视图模型（P-10）。
 *
 * <p>这个对话框体现的是 BR-404 的核心约定：<b>用户改的不是余额本身，而是一次调整</b>。
 * 因此界面必须让他看到两件事——"系统现在记的是多少"和"这次要调整多少"，
 * 调整结果是一笔可查询、可作废的账单（而不是把余额偷偷改掉）。
 *
 * <p>差额在 Service 里于事务内重新计算，这里显示的是<b>预览</b>：如果差额与用户看到的不一致
 * （例如期间又有新账单），Service 会按最新余额执行，因此预览只是参考。
 */
public final class BalanceAdjustViewModel {

    private final AccountService accountService;
    private final TransactionService transactionService;
    private final FamilyFinanceService familyFinance;
    private final SecuritySession session;

    private final ReadOnlyStringWrapper accountTitle = new ReadOnlyStringWrapper("");
    private final ReadOnlyStringWrapper systemBalanceText = new ReadOnlyStringWrapper("");
    private final ReadOnlyStringWrapper deltaText = new ReadOnlyStringWrapper("");
    private final ReadOnlyStringWrapper deltaHint = new ReadOnlyStringWrapper("");
    private final ReadOnlyStringWrapper errorText = new ReadOnlyStringWrapper("");
    private final StringProperty actualBalanceInput = new SimpleStringProperty("");
    private final StringProperty remarkInput = new SimpleStringProperty("");

    private long accountId;

    public BalanceAdjustViewModel(AccountService accountService, TransactionService transactionService) {
        this.accountService = accountService;
        this.transactionService = transactionService;
        this.familyFinance = null;
        this.session = null;
        actualBalanceInput.addListener((observable, old, now) -> refreshDelta());
    }

    public BalanceAdjustViewModel(AccountService accountService, TransactionService transactionService,
            FamilyFinanceService familyFinance, SecuritySession session) {
        this.accountService = accountService;
        this.transactionService = transactionService;
        this.familyFinance = familyFinance;
        this.session = session;
        actualBalanceInput.addListener((observable, old, now) -> refreshDelta());
    }

    private Account account() {
        return familyFinance == null ? accountService.require(accountId)
                : familyFinance.account(session.requireCurrent(), accountId);
    }

    public ReadOnlyStringProperty accountTitleProperty() {
        return accountTitle.getReadOnlyProperty();
    }

    public ReadOnlyStringProperty systemBalanceTextProperty() {
        return systemBalanceText.getReadOnlyProperty();
    }

    public ReadOnlyStringProperty deltaTextProperty() {
        return deltaText.getReadOnlyProperty();
    }

    /** 差额说明：正数表示"系统记少了"、负数表示"系统记多了"，用用户能理解的说法。 */
    public ReadOnlyStringProperty deltaHintProperty() {
        return deltaHint.getReadOnlyProperty();
    }

    public ReadOnlyStringProperty errorTextProperty() {
        return errorText.getReadOnlyProperty();
    }

    public StringProperty actualBalanceInputProperty() {
        return actualBalanceInput;
    }

    public StringProperty remarkInputProperty() {
        return remarkInput;
    }

    public long accountId() {
        return accountId;
    }

    /** 打开对话框时载入账户信息。 */
    public void load(long accountId) {
        this.accountId = accountId;
        Account account = account();
        accountTitle.set(String.format("调整「%s」的余额", account.name()));
        systemBalanceText.set("系统当前余额：" + account.balanceMinor().format());
        actualBalanceInput.set(account.balanceMinor().toPlainString());
        remarkInput.set("");
        refreshDelta();
    }

    /** 重新读取系统余额（对话框每次打开都刷新，避免显示过期数字）。 */
    public void refreshSystemBalance() {
        if (accountId > 0) {
            systemBalanceText.set("系统当前余额：" + account().balanceMinor().format());
            refreshDelta();
        }
    }

    /** 差额预览（用户可以据此确认自己没输错）。 */
    public java.util.Optional<Money> deltaPreview() {
        Money actual = parseActual().orElse(null);
        if (actual == null) {
            return java.util.Optional.empty();
        }
        return java.util.Optional.of(actual.subtract(account().balanceMinor()));
    }

    public boolean canConfirm() {
        return parseActual().isPresent();
    }

    /**
     * 执行调整；返回提示文案。
     *
     * <p>差额为 0 时由 Service 拒绝为"无需调整"——因此重复点击"确认"不会产生第二笔调整。
     */
    public String confirm() {
        Money actual = parseActual().orElseThrow(() ->
                new com.billing.infra.ValidationException(java.util.List.of(
                        new com.billing.infra.ValidationException.FieldError("actualBalance",
                                errorText.get().isEmpty() ? "请输入实际余额" : errorText.get()))));
        SaveOutcome outcome = familyFinance == null
                ? transactionService.adjustBalance(null, accountId, actual, remarkInput.get())
                : familyFinance.adjustBalance(session.requireCurrent(), accountId, actual, remarkInput.get());
        return String.format("已生成余额调整账单 %s，账户余额现已为 %s",
                transactionService.require(outcome.txnId()).amountMinor().format(),
                account().balanceMinor().format());
    }

    private java.util.Optional<Money> parseActual() {
        MoneyInput.Result result = MoneyInput.parse(actualBalanceInput.get());
        if (result.hasError()) {
            errorText.set(result.error().orElseThrow());
            return java.util.Optional.empty();
        }
        if (!result.hasValue()) {
            errorText.set("");
            return java.util.Optional.empty();
        }
        errorText.set("");
        return result.value();
    }

    private void refreshDelta() {
        if (accountId <= 0) {
            return;
        }
        MoneyInput.Result parsed = MoneyInput.parse(actualBalanceInput.get());
        if (parsed.hasError() || !parsed.hasValue()) {
            deltaText.set("");
            deltaHint.set("");
            return;
        }
        Money delta = parsed.value().orElseThrow().subtract(account().balanceMinor());
        if (delta.isZero()) {
            deltaText.set("无需调整");
            deltaHint.set("实际余额与系统记录一致，确认后不会有任何变化（不会生成账单）。");
            return;
        }
        deltaText.set((delta.isPositive() ? "+" : "-") + delta.abs().format());
        deltaHint.set(delta.isPositive()
                ? "系统记录比实际少了这么多，将生成一笔「余额调整」收入（不计入收支统计）。"
                : "系统记录比实际多了这么多，将生成一笔「余额调整」支出（不计入收支统计）。");
    }
}
