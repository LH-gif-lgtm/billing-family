package com.billing.ui.viewmodel;

import com.billing.domain.BalanceBreakdown;
import com.billing.domain.Money;
import com.billing.domain.PageResult;
import com.billing.domain.TxnQuery;
import com.billing.domain.TxnType;
import com.billing.domain.TxnView;
import com.billing.service.AccountService;
import com.billing.service.TransactionService;
import com.billing.service.FamilyFinanceService;
import com.billing.security.SecuritySession;
import java.time.LocalDate;
import java.util.List;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

/**
 * 账户详情区（P-09）：余额构成六项分解 + 该账户最近流水。
 *
 * <p>余额构成是"余额可解释"（INV-1）最直接的界面体现：用户能自己把六项加起来核对。
 * 六项之和与余额不一致时（缓存被破坏），这里会显示一条明确的提示，而不是把这个差异藏起来——
 * 用户可以据此到「数据安全」执行修复（G-18）。
 */
public final class AccountDetailViewModel {

    /** 余额构成的一行：名称 + 金额 + 是否参与"加总"。 */
    public record BreakdownRow(String label, String amountText, long amountMinor, boolean negative) {
    }

    /** 流水行：时间是展示形式，金额带符号与颜色语义。 */
    public record TxnRow(long id, String timeText, String categoryPath, String remarkText,
                         String amountText, boolean income, boolean transfer, String statusLabel) {
    }

    private final AccountService accountService;
    private final TransactionService transactionService;
    private final FamilyFinanceService familyFinance;
    private final SecuritySession session;

    private final ObservableList<BreakdownRow> breakdown = FXCollections.observableArrayList();
    private final ObservableList<TxnRow> transactions = FXCollections.observableArrayList();
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("账户详情");
    private final ReadOnlyStringWrapper computedBalanceText = new ReadOnlyStringWrapper("");
    private final ReadOnlyStringWrapper adjustmentsNote = new ReadOnlyStringWrapper("");
    private final ReadOnlyStringWrapper consistencyWarning = new ReadOnlyStringWrapper("");

    public AccountDetailViewModel(AccountService accountService, TransactionService transactionService) {
        this.accountService = accountService;
        this.transactionService = transactionService;
        this.familyFinance = null;
        this.session = null;
    }

    public AccountDetailViewModel(AccountService accountService, TransactionService transactionService,
            FamilyFinanceService familyFinance, SecuritySession session) {
        this.accountService = accountService;
        this.transactionService = transactionService;
        this.familyFinance = familyFinance;
        this.session = session;
    }

    public ObservableList<BreakdownRow> breakdown() {
        return breakdown;
    }

    public ObservableList<TxnRow> transactions() {
        return transactions;
    }

    public ReadOnlyStringProperty titleProperty() {
        return title.getReadOnlyProperty();
    }

    public ReadOnlyStringProperty computedBalanceTextProperty() {
        return computedBalanceText.getReadOnlyProperty();
    }

    /** 余额调整的说明（存在调整时提示"其中含余额调整 X"，避免用户以为账错了）。 */
    public ReadOnlyStringProperty adjustmentsNoteProperty() {
        return adjustmentsNote.getReadOnlyProperty();
    }

    /** 一致性告警：不为空说明缓存余额与流水不符，需要修复。 */
    public ReadOnlyStringProperty consistencyWarningProperty() {
        return consistencyWarning.getReadOnlyProperty();
    }

    public void clear() {
        title.set("账户详情");
        breakdown.clear();
        transactions.clear();
        computedBalanceText.set("");
        adjustmentsNote.set("");
        consistencyWarning.set("");
    }

    /** 加载指定账户的构成与流水（最近 200 笔）。 */
    public void load(long accountId) {
        com.billing.domain.Account account = familyFinance == null ? accountService.require(accountId)
                : familyFinance.account(session.requireCurrent(), accountId);
        title.set(String.format("%s %s", account.name(), account.type().label()));

        if (familyFinance != null) {
            breakdown.setAll(new BreakdownRow("当前可见余额", account.balanceMinor().format(),
                    account.balanceMinor().toMinor(), account.balanceMinor().isNegative()));
            computedBalanceText.set(account.balanceMinor().format());
            adjustmentsNote.set("余额构成受交易隐私权限保护，仅展示当前可见账户余额");
            consistencyWarning.set("");
            loadTransactions(accountId);
            return;
        }

        BalanceBreakdown parts = accountService.breakdown(accountId);
        breakdown.setAll(
                new BreakdownRow("初始余额", parts.initial().format(), parts.initialMinor(), false),
                new BreakdownRow("收入", parts.income().format(), parts.incomeMinor(), false),
                new BreakdownRow("支出", parts.expense().format(), parts.expenseMinor(), true),
                new BreakdownRow("转入", parts.transferIn().format(), parts.transferInMinor(), false),
                new BreakdownRow("转出", parts.transferOut().format(), parts.transferOutMinor(), true),
                new BreakdownRow("余额调整", parts.adjustment().format(), parts.adjustmentMinor(),
                        parts.adjustmentMinor() < 0));

        computedBalanceText.set(parts.computedBalance().format());
        adjustmentsNote.set(parts.adjustmentMinor() == 0 ? ""
                : String.format("其中余额调整合计 %s（不计入收支统计）", parts.adjustment().format()));
        consistencyWarning.set(parts.isConsistent() ? ""
                : String.format("注意：记录的余额是 %s，按流水重算应为 %s（差异 %s）。"
                        + "请到「数据安全」执行数据库检查与修复。",
                        parts.cachedBalance().format(), parts.computedBalance().format(),
                        Money.ofMinor(Math.abs(parts.discrepancyMinor())).format()));

        loadTransactions(accountId);
    }

    /** 加载该账户的最近流水（含转入），已作废的以灰字标注但仍可见。 */
    public void loadTransactions(long accountId) {
        TxnQuery query = TxnQuery.builder()
                .accountId(accountId)
                .includeVoided(true)
                .pageSize(200)
                .build();
        PageResult<TxnView> page = familyFinance == null ? transactionService.search(query)
                : familyFinance.transactions(session.requireCurrent(), query);
        transactions.setAll(page.items().stream().map(this::toRow).toList());
    }

    /** 固定日期范围的统计口径合计（供详情区顶部展示，后续报表页会复用同一口径）。 */
    public List<TxnView> recent(int limit) {
        TxnQuery query = TxnQuery.builder()
                .dateFrom(LocalDate.now().minusMonths(1))
                .includeVoided(true)
                .pageSize(limit)
                .build();
        PageResult<TxnView> page = familyFinance == null ? transactionService.search(query)
                : familyFinance.transactions(session.requireCurrent(), query);
        return page.items();
    }

    private TxnRow toRow(TxnView view) {
        long signed = view.txn().signedAmountMinorFor(view.txn().accountId());
        String amountText = view.txn().isTransfer()
                ? (signed < 0 ? "-" + view.txn().amountMinor().format()
                              : "+" + view.txn().amountMinor().format())
                : (view.txn().txnType() == TxnType.INCOME
                        ? "+" + view.txn().amountMinor().format()
                        : "-" + view.txn().amountMinor().format());
        return new TxnRow(view.txn().id(),
                com.billing.infra.Formatters.toDisplay(view.txn().txnTime()),
                view.categoryPath().isEmpty() ? view.accountPath() : view.categoryPath(),
                view.txn().remark() == null ? "" : view.txn().remark(),
                amountText,
                view.txn().txnType() == TxnType.INCOME,
                view.txn().isTransfer(),
                view.txn().status().label());
    }
}
