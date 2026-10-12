package com.billing.service;

import com.billing.db.TxManager;
import com.billing.domain.Account;
import com.billing.domain.Budget;
import com.billing.domain.BudgetPeriod;
import com.billing.domain.DataVisibility;
import com.billing.domain.DateRange;
import com.billing.domain.Money;
import com.billing.domain.PageResult;
import com.billing.domain.PeriodTotals;
import com.billing.domain.RecurringRule;
import com.billing.domain.SavingsGoal;
import com.billing.domain.SavingsGoalStatus;
import com.billing.domain.SecuredResourceType;
import com.billing.domain.TxnQuery;
import com.billing.domain.TxnView;
import com.billing.repository.AuthorizedFamilyFinanceRepository;
import com.billing.repository.FamilySecurityRepository;
import com.billing.security.AccessContext;
import com.billing.security.AccessControlService;
import com.billing.security.AccessDeniedException;
import com.billing.security.AuthenticationService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.ArrayList;

/** Single trusted boundary for family finance reads and writes. */
public final class FamilyFinanceService {
    private final AuthorizedFamilyFinanceRepository repository;
    private final AuthorizedFinanceQueryService transactionQueries;
    private final FamilySecurityRepository securityRepository;
    private final AuthenticationService authentication;
    private final AccessControlService accessControl;
    private final AccountService accounts;
    private final TransactionService transactions;
    private final BudgetService budgets;
    private final TxManager txManager;
    private final Clock clock;

    public FamilyFinanceService(AuthorizedFamilyFinanceRepository repository,
            AuthorizedFinanceQueryService transactionQueries,
            FamilySecurityRepository securityRepository, AuthenticationService authentication,
            AccessControlService accessControl, AccountService accounts,
            TransactionService transactions, BudgetService budgets, TxManager txManager, Clock clock) {
        this.repository = repository;
        this.transactionQueries = transactionQueries;
        this.securityRepository = securityRepository;
        this.authentication = authentication;
        this.accessControl = accessControl;
        this.accounts = accounts;
        this.transactions = transactions;
        this.budgets = budgets;
        this.txManager = txManager;
        this.clock = clock;
    }

    public List<Account> accounts(AccessContext actor, boolean activeOnly) {
        authorize(actor);
        return repository.accounts(actor, activeOnly, now());
    }

    public Account account(AccessContext actor, long id) {
        authorize(actor);
        return repository.account(actor, id, now()).orElseThrow(AccessDeniedException::new);
    }

    public Money visibleAssets(AccessContext actor) {
        authorize(actor);
        return repository.visibleBalanceTotal(actor, now());
    }

    public PageResult<TxnView> transactions(AccessContext actor, TxnQuery query) {
        return transactionQueries.searchTransactions(actor, query);
    }

    public TxnView transaction(AccessContext actor, long id) {
        return transactionQueries.transactionDetail(actor, id);
    }

    public PeriodTotals totals(AccessContext actor, DateRange range) {
        authorize(actor);
        return repository.periodTotals(actor, range, now());
    }

    public List<AuthorizedFamilyFinanceRepository.AggregateRow> categoryTotals(
            AccessContext actor, DateRange range, com.billing.domain.TxnType type) {
        authorize(actor);
        return repository.categoryTotals(actor, range, type, now());
    }

    public List<AuthorizedFamilyFinanceRepository.AggregateRow> dailyTotals(
            AccessContext actor, DateRange range) {
        authorize(actor);
        return repository.dailyTotals(actor, range, now());
    }

    public List<Budget> budgets(AccessContext actor, BudgetPeriod period, String key) {
        authorize(actor);
        return repository.budgets(actor, period, key, now());
    }

    public List<RecurringRule> recurringRules(AccessContext actor) {
        authorize(actor);
        return repository.recurringRules(actor, now());
    }

    public List<SavingsGoal> savingsGoals(AccessContext actor) {
        authorize(actor);
        return repository.goals(actor, now());
    }

    public long createAccount(AccessContext actor, AccountService.CreateCommand command,
            DataVisibility visibility) {
        requireWriter(actor);
        return txManager.inTransaction(() -> {
            long id = accounts.create(command);
            accessControl.assign(actor, SecuredResourceType.ACCOUNT, id, actor.memberId(), visibility);
            return id;
        });
    }

    public Budget saveBudget(AccessContext actor, BudgetPeriod period, String key, Long categoryId,
            Money amount, int warn, int alert, int severe, String remark, DataVisibility visibility) {
        requireWriter(actor);
        return txManager.inTransaction(() -> {
            com.billing.domain.BudgetUsage usage = budgets.save(period, key, categoryId, amount,
                    warn, alert, severe, remark);
            accessControl.assign(actor, SecuredResourceType.BUDGET, usage.budget().id(),
                    actor.memberId(), visibility);
            return usage.budget();
        });
    }

    public long createSavingsGoal(AccessContext actor, String name, Money target, Money saved,
            LocalDate targetDate, DataVisibility visibility) {
        requireWriter(actor);
        return txManager.inTransaction(() -> {
            SavingsGoal goal = new SavingsGoal(null, actor.householdId(), actor.memberId(), name,
                    target, saved, targetDate, visibility, SavingsGoalStatus.ACTIVE, null, null);
            long id = repository.insertGoal(goal, now());
            accessControl.assign(actor, SecuredResourceType.SAVINGS_GOAL, id, actor.memberId(), visibility);
            return id;
        });
    }

    public SaveOutcome createTransaction(AccessContext actor, TransactionCommand command,
            DataVisibility requestedVisibility) {
        requireWriter(actor);
        FamilySecurityRepository.ResourceAccess source = requireAccountUse(actor, command.accountId());
        FamilySecurityRepository.ResourceAccess target = command.targetAccountId() == null ? null
                : requireAccountUse(actor, command.targetAccountId());
        DataVisibility effective = transactionVisibility(source, target, requestedVisibility);
        TransactionCommand owned = command.withMember(actor.memberId());
        return txManager.inTransaction(() -> {
            SaveOutcome result = transactions.create(owned);
            if (result.isNeedsConfirmation()) {
                List<SaveOutcome.Warning> visibleWarnings = new ArrayList<>();
                boolean removedPrivateDuplicate = false;
                for (SaveOutcome.Warning warning : result.warnings()) {
                    if (warning.related() == null) {
                        visibleWarnings.add(warning);
                        continue;
                    }
                    try {
                        accessControl.requireView(actor, SecuredResourceType.TXN,
                                warning.related().txn().id());
                        visibleWarnings.add(warning);
                    } catch (AccessDeniedException denied) {
                        removedPrivateDuplicate = true;
                    }
                }
                if (removedPrivateDuplicate && visibleWarnings.isEmpty()) {
                    result = transactions.create(owned.confirmedByUser());
                } else if (visibleWarnings.size() != result.warnings().size()) {
                    return SaveOutcome.needsConfirmation(visibleWarnings);
                }
            }
            if (result.isSaved() && !result.alreadySaved()) {
                accessControl.assign(actor, SecuredResourceType.TXN, result.txnId(), actor.memberId(), effective);
            } else if (result.alreadySaved()) {
                accessControl.requireView(actor, SecuredResourceType.TXN, result.txnId());
            }
            return result;
        });
    }

    public void changeVisibility(AccessContext actor, SecuredResourceType type, long resourceId,
            DataVisibility visibility) {
        authentication.requireRecentVerification(actor);
        accessControl.requireModify(actor, type, resourceId);
        FamilySecurityRepository.ResourceAccess existing = securityRepository.access(type, resourceId)
                .orElseThrow(AccessDeniedException::new);
        accessControl.assign(actor, type, resourceId, existing.ownerMemberId(), visibility);
    }

    private FamilySecurityRepository.ResourceAccess requireAccountUse(AccessContext actor, long id) {
        accessControl.requireView(actor, SecuredResourceType.ACCOUNT, id);
        FamilySecurityRepository.ResourceAccess access = securityRepository
                .access(SecuredResourceType.ACCOUNT, id).orElseThrow(AccessDeniedException::new);
        if (!actor.role().canWrite()) throw new AccessDeniedException();
        return access;
    }

    private static DataVisibility transactionVisibility(FamilySecurityRepository.ResourceAccess source,
            FamilySecurityRepository.ResourceAccess target, DataVisibility requested) {
        if (source.visibility() == DataVisibility.FAMILY
                || (target != null && target.visibility() == DataVisibility.FAMILY)) {
            if (target != null && (source.visibility() != DataVisibility.FAMILY
                    || target.visibility() != DataVisibility.FAMILY)) {
                throw new com.billing.infra.BusinessException(
                        "共享账户只能与共享账户转账，避免通过余额变化泄露私人账户信息。");
            }
            return DataVisibility.FAMILY;
        }
        return requested == null ? DataVisibility.PRIVATE : requested;
    }

    private void requireWriter(AccessContext actor) {
        authorize(actor);
        if (!actor.role().canWrite()) throw new AccessDeniedException();
    }

    private void authorize(AccessContext actor) { authentication.requireActiveSession(actor); }
    private LocalDateTime now() { return LocalDateTime.now(clock).withNano(0); }
}
