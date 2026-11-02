package com.billing.service;

import com.billing.db.TxManager;
import com.billing.domain.Account;
import com.billing.domain.AuthorizedRecurringRuleView;
import com.billing.domain.AuthorizedBudgetView;
import com.billing.domain.Budget;
import com.billing.domain.BudgetPeriod;
import com.billing.domain.BudgetUsage;
import com.billing.domain.ActiveStatus;
import com.billing.domain.DataVisibility;
import com.billing.domain.DateRange;
import com.billing.domain.Money;
import com.billing.domain.PageResult;
import com.billing.domain.PeriodTotals;
import com.billing.domain.RecurringRule;
import com.billing.domain.RecurringOccurrence;
import com.billing.domain.RecurrenceFrequency;
import com.billing.domain.RecurringStatus;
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
import java.util.Optional;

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
    private final RecurringService recurring;
    private final CategoryService categories;
    private final MemberService members;
    private final TxManager txManager;
    private final Clock clock;
    private final AuditService audit;

    public FamilyFinanceService(AuthorizedFamilyFinanceRepository repository,
            AuthorizedFinanceQueryService transactionQueries,
            FamilySecurityRepository securityRepository, AuthenticationService authentication,
            AccessControlService accessControl, AccountService accounts,
            TransactionService transactions, BudgetService budgets, TxManager txManager, Clock clock,
            AuditService audit, RecurringService recurring, CategoryService categories,
            MemberService members) {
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
        this.audit = audit;
        this.recurring = recurring;
        this.categories = categories;
        this.members = members;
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

    /** 数据/授权版本：用于 UI 在窗口焦点回归时发现外部连接提交。 */
    public com.billing.domain.AnalysisRevision analysisRevision(AccessContext actor) {
        return transactionQueries.analysisRevision(actor);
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

    public List<AuthorizedFamilyFinanceRepository.MemberAggregateRow> memberTotals(
            AccessContext actor, DateRange range) {
        authorize(actor);
        return repository.memberTotals(actor, range, now());
    }

    public List<Budget> budgets(AccessContext actor, BudgetPeriod period, String key) {
        authorize(actor);
        return repository.budgets(actor, period, key, now());
    }

    public List<BudgetUsage> budgetUsages(AccessContext actor, BudgetPeriod period, String key) {
        authorize(actor);
        return repository.budgets(actor, period, key, now()).stream()
                .map(budget -> new BudgetUsage(budget,
                        budget.categoryId() == null ? "总预算" : categories.pathOf(budget.categoryId()),
                        repository.budgetSpent(actor, budget, now())))
                .toList();
    }

    public List<RecurringRule> recurringRules(AccessContext actor) {
        authorize(actor);
        return repository.recurringRules(actor, now());
    }

    public List<AuthorizedRecurringRuleView> analysisRecurringRules(AccessContext actor) {
        authorize(actor);
        return repository.analysisRecurringRules(actor, now());
    }

    public List<AuthorizedBudgetView> analysisBudgets(AccessContext actor) {
        authorize(actor);
        return repository.analysisBudgets(actor, now());
    }

    public List<RecurringOccurrence> analysisOccurrences(AccessContext actor, DateRange range) {
        authorize(actor);
        return repository.analysisOccurrences(actor, range, now());
    }

    public long pendingRecurringCount(AccessContext actor) {
        authorize(actor);
        return repository.pendingRecurringCount(actor, now());
    }

    public List<RecurringOccurrence> pendingRecurringOccurrences(AccessContext actor) {
        authorize(actor);
        return repository.pendingRecurringOccurrences(actor, now());
    }

    public List<RecurringService.PendingRow> pendingRecurringRows(AccessContext actor) {
        authorize(actor);
        java.util.Map<Long, RecurringRule> rulesById = new java.util.LinkedHashMap<>();
        recurringRules(actor).forEach(rule -> rulesById.put(rule.id(), rule));
        java.util.Map<Long, Account> accountsById = new java.util.LinkedHashMap<>();
        accounts(actor, false).forEach(account -> accountsById.put(account.id(), account));
        List<RecurringService.PendingRow> rows = new ArrayList<>();
        for (RecurringOccurrence occurrence : pendingRecurringOccurrences(actor)) {
            RecurringRule rule = rulesById.get(occurrence.ruleId());
            if (rule == null) continue;
            String categoryPath = rule.categoryId() == null ? "—" : categories.pathOf(rule.categoryId());
            String memberName = rule.memberId() == null ? "" : members.require(rule.memberId()).name();
            Account account = accountsById.get(rule.accountId());
            rows.add(new RecurringService.PendingRow(occurrence, rule,
                    account == null ? "—" : account.name(), categoryPath, memberName));
        }
        return rows;
    }

    public void generateDueRecurring(AccessContext actor, LocalDate today) {
        requireWriter(actor);
        recurring.generateDue(actor, today);
    }

    public long createRecurringRule(AccessContext actor, String name, com.billing.domain.TxnType txnType,
            Money amount, long accountId, Long categoryId, RecurrenceFrequency frequency,
            int intervalCount, LocalDate startDate, LocalDate endDate, String remark,
            DataVisibility visibility) {
        requireWriter(actor);
        requireAccountUse(actor, accountId);
        return txManager.inTransaction(() -> {
            long id = recurring.createRule(actor, name, txnType, amount, accountId, categoryId,
                    actor.memberId(), frequency, intervalCount, startDate, endDate, remark);
            accessControl.assign(actor, SecuredResourceType.RECURRING_RULE, id,
                    actor.memberId(), visibility);
            return id;
        });
    }

    public void updateRecurringRule(AccessContext actor, long ruleId, String name,
            com.billing.domain.TxnType txnType, Money amount, long accountId, Long categoryId,
            RecurrenceFrequency frequency, int intervalCount, LocalDate startDate,
            LocalDate endDate, String remark) {
        accessControl.requireModify(actor, SecuredResourceType.RECURRING_RULE, ruleId);
        requireAccountUse(actor, accountId);
        recurring.updateRule(actor, ruleId, name, txnType, amount, accountId, categoryId,
                actor.memberId(), frequency, intervalCount, startDate, endDate, remark);
    }

    public void setRecurringStatus(AccessContext actor, long ruleId, RecurringStatus status) {
        accessControl.requireModify(actor, SecuredResourceType.RECURRING_RULE, ruleId);
        if (status == RecurringStatus.PAUSED) recurring.pause(actor, ruleId);
        else if (status == RecurringStatus.ACTIVE) recurring.resume(actor, ruleId);
        else recurring.end(actor, ruleId);
    }

    public void deleteRecurringRule(AccessContext actor, long ruleId) {
        accessControl.requireModify(actor, SecuredResourceType.RECURRING_RULE, ruleId);
        recurring.deleteRule(actor, ruleId);
    }

    public long confirmRecurring(AccessContext actor, long occurrenceId, TransactionCommand command) {
        requireWriter(actor);
        RecurringRule rule = repository.recurringRuleForOccurrence(actor, occurrenceId, now())
                .orElseThrow(AccessDeniedException::new);
        accessControl.requireModify(actor, SecuredResourceType.RECURRING_RULE, rule.id());
        FamilySecurityRepository.ResourceAccess ruleAccess = securityRepository
                .access(SecuredResourceType.RECURRING_RULE, rule.id()).orElseThrow(AccessDeniedException::new);
        return txManager.inTransaction(() -> {
            long txnId = recurring.confirm(actor, occurrenceId, command.withMember(ruleAccess.ownerMemberId()));
            accessControl.assign(actor, SecuredResourceType.TXN, txnId,
                    ruleAccess.ownerMemberId(), ruleAccess.visibility());
            return txnId;
        });
    }

    public void skipRecurring(AccessContext actor, long occurrenceId, String reason) {
        RecurringRule rule = repository.recurringRuleForOccurrence(actor, occurrenceId, now())
                .orElseThrow(AccessDeniedException::new);
        accessControl.requireModify(actor, SecuredResourceType.RECURRING_RULE, rule.id());
        recurring.skip(actor, occurrenceId, reason);
    }

    public int expireRecurring(AccessContext actor, int days) {
        requireWriter(actor);
        LocalDate before = LocalDate.now(clock).minusDays(Math.max(1, days));
        return txManager.inTransaction(() -> repository.expirePendingRecurring(
                actor, before, now(), now()));
    }

    public List<SavingsGoal> savingsGoals(AccessContext actor) {
        authorize(actor);
        return repository.goals(actor, now());
    }

    public long createAccount(AccessContext actor, AccountService.CreateCommand command,
            DataVisibility visibility) {
        requireWriter(actor);
        return txManager.inTransaction(() -> {
            long id = accounts.create(actor, command);
            accessControl.assign(actor, SecuredResourceType.ACCOUNT, id, actor.memberId(), visibility);
            return id;
        });
    }

    public Budget saveBudget(AccessContext actor, BudgetPeriod period, String key, Long categoryId,
            Money amount, int warn, int alert, int severe, String remark, DataVisibility visibility) {
        requireWriter(actor);
        return txManager.inTransaction(() -> {
            Optional<Long> existingId = repository.budgetId(period, key, categoryId);
            FamilySecurityRepository.ResourceAccess existingAccess = null;
            if (existingId.isPresent()) {
                accessControl.requireModify(actor, SecuredResourceType.BUDGET, existingId.get());
                existingAccess = securityRepository.access(SecuredResourceType.BUDGET, existingId.get())
                        .orElseThrow(AccessDeniedException::new);
            }
            com.billing.domain.BudgetUsage usage = budgets.save(actor, period, key, categoryId, amount,
                    warn, alert, severe, remark);
            long owner = existingAccess == null ? actor.memberId() : existingAccess.ownerMemberId();
            DataVisibility effective = existingAccess == null ? visibility : existingAccess.visibility();
            accessControl.assign(actor, SecuredResourceType.BUDGET, usage.budget().id(), owner, effective);
            return usage.budget();
        });
    }

    public void deleteBudget(AccessContext actor, long budgetId) {
        accessControl.requireModify(actor, SecuredResourceType.BUDGET, budgetId);
        budgets.delete(actor, budgetId);
    }

    public void setBudgetActive(AccessContext actor, long budgetId, boolean active) {
        accessControl.requireModify(actor, SecuredResourceType.BUDGET, budgetId);
        budgets.setStatus(actor, budgetId, active ? ActiveStatus.ACTIVE : ActiveStatus.INACTIVE);
    }

    public int copyPreviousBudgets(AccessContext actor, BudgetPeriod period, String key) {
        requireWriter(actor);
        String previousKey = period.previousKey(key);
        int copied = 0;
        for (Budget source : budgets(actor, period, previousKey)) {
            if (repository.budgetId(period, key, source.categoryId()).isPresent()) continue;
            saveBudget(actor, period, key, source.categoryId(), source.amount(), source.warnPercent(),
                    source.alertPercent(), source.severePercent(), source.remark(), DataVisibility.PRIVATE);
            copied++;
        }
        return copied;
    }

    public long createSavingsGoal(AccessContext actor, String name, Money target, Money saved,
            LocalDate targetDate, DataVisibility visibility) {
        requireWriter(actor);
        return txManager.inTransaction(() -> {
            SavingsGoal goal = new SavingsGoal(null, actor.householdId(), actor.memberId(), name,
                    target, saved, targetDate, visibility, SavingsGoalStatus.ACTIVE, null, null);
            long id = repository.insertGoal(goal, now());
            accessControl.assign(actor, SecuredResourceType.SAVINGS_GOAL, id, actor.memberId(), visibility);
            audit.success(actor, com.billing.domain.AuditAction.SAVINGS_GOAL_CREATE, "SAVINGS_GOAL", id,
                    java.util.Map.of("name", name, "visibility", visibility.name()));
            return id;
        });
    }

    public void updateAccount(AccessContext actor, AccountService.UpdateCommand command) {
        accessControl.requireModify(actor, SecuredResourceType.ACCOUNT, command.id());
        accounts.update(actor, command);
    }

    public void setAccountActive(AccessContext actor, long accountId, boolean active) {
        accessControl.requireModify(actor, SecuredResourceType.ACCOUNT, accountId);
        if (active) accounts.activate(actor, accountId); else accounts.deactivate(actor, accountId);
    }

    public void deleteEmptyAccount(AccessContext actor, long accountId) {
        accessControl.requireModify(actor, SecuredResourceType.ACCOUNT, accountId);
        accounts.deleteIfEmpty(actor, accountId);
    }

    public SaveOutcome adjustBalance(AccessContext actor, long accountId, Money actual, String remark) {
        accessControl.requireModify(actor, SecuredResourceType.ACCOUNT, accountId);
        FamilySecurityRepository.ResourceAccess accountAccess = securityRepository
                .access(SecuredResourceType.ACCOUNT, accountId).orElseThrow(AccessDeniedException::new);
        return txManager.inTransaction(() -> {
            SaveOutcome outcome = transactions.adjustBalance(actor, accountId, actual, remark);
            accessControl.assign(actor, SecuredResourceType.TXN, outcome.txnId(),
                    accountAccess.ownerMemberId(), accountAccess.visibility());
            return outcome;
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
            SaveOutcome result = transactions.create(actor, owned);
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
                    result = transactions.create(actor, owned.confirmedByUser());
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

    public SaveOutcome updateTransaction(AccessContext actor, long txnId, TransactionCommand command) {
        accessControl.requireModify(actor, SecuredResourceType.TXN, txnId);
        FamilySecurityRepository.ResourceAccess existing = securityRepository
                .access(SecuredResourceType.TXN, txnId).orElseThrow(AccessDeniedException::new);
        FamilySecurityRepository.ResourceAccess source = requireAccountUse(actor, command.accountId());
        FamilySecurityRepository.ResourceAccess target = command.targetAccountId() == null ? null
                : requireAccountUse(actor, command.targetAccountId());
        DataVisibility effective = transactionVisibility(source, target, existing.visibility());
        TransactionCommand owned = command.withMember(existing.ownerMemberId());
        return txManager.inTransaction(() -> {
            SaveOutcome result = transactions.update(actor, txnId, owned);
            if (result.isSaved()) {
                accessControl.assign(actor, SecuredResourceType.TXN, txnId,
                        existing.ownerMemberId(), effective);
            }
            return result;
        });
    }

    public void voidTransaction(AccessContext actor, long txnId, String reason) {
        accessControl.requireModify(actor, SecuredResourceType.TXN, txnId);
        transactions.voidTxn(actor, txnId, reason);
    }

    public void unvoidTransaction(AccessContext actor, long txnId) {
        accessControl.requireModify(actor, SecuredResourceType.TXN, txnId);
        transactions.unvoid(actor, txnId);
    }

    public TransactionService.BatchVoidResult voidTransactions(AccessContext actor,
            List<Long> txnIds, String reason) {
        authorize(actor);
        for (Long txnId : txnIds) {
            accessControl.requireModify(actor, SecuredResourceType.TXN, txnId);
        }
        return transactions.voidBatch(actor, txnIds, reason);
    }

    public void changeVisibility(AccessContext actor, SecuredResourceType type, long resourceId,
            DataVisibility visibility) {
        authentication.requireRecentVerification(actor);
        accessControl.requireModify(actor, type, resourceId);
        FamilySecurityRepository.ResourceAccess existing = securityRepository.access(type, resourceId)
                .orElseThrow(AccessDeniedException::new);
        txManager.inTransaction(() -> {
            accessControl.assign(actor, type, resourceId, existing.ownerMemberId(), visibility);
            audit.success(actor, com.billing.domain.AuditAction.VISIBILITY_CHANGE, type.name(), resourceId,
                    java.util.Map.of("visibility", existing.visibility().name()),
                    java.util.Map.of("visibility", visibility.name()));
        });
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
