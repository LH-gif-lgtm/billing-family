package com.billing.service;

import com.billing.domain.Account;
import com.billing.domain.AnalysisRevision;
import com.billing.domain.AuthorizedRecurringRuleView;
import com.billing.domain.Budget;
import com.billing.domain.BudgetPeriod;
import com.billing.domain.BudgetUsage;
import com.billing.domain.Category;
import com.billing.domain.CategoryType;
import com.billing.domain.DateRange;
import com.billing.domain.Money;
import com.billing.domain.PeriodTotals;
import com.billing.domain.RecurringOccurrence;
import com.billing.domain.RecurringRule;
import com.billing.domain.Txn;
import com.billing.domain.TxnQuery;
import com.billing.domain.TxnType;
import com.billing.domain.TxnView;
import com.billing.report.AccountFlowReport;
import com.billing.report.AnnualReport;
import com.billing.report.BudgetAttributionReport;
import com.billing.report.BudgetVarianceReport;
import com.billing.report.CategoryReport;
import com.billing.report.ComparisonMode;
import com.billing.report.ExpenseStructureReport;
import com.billing.report.MemberCategoryReport;
import com.billing.report.MemberReport;
import com.billing.report.ReportComparison;
import com.billing.report.ReportDetailReport;
import com.billing.report.ReportMetadata;
import com.billing.report.ReportPeriod;
import com.billing.report.ReportRequest;
import com.billing.report.ReportResult;
import com.billing.report.ReportStatus;
import com.billing.report.ReportSummary;
import com.billing.report.ReportType;
import com.billing.report.SavingsReport;
import com.billing.report.StructuralReport;
import com.billing.report.TimeDistributionReport;
import com.billing.repository.TxnRepository;
import com.billing.security.AccessContext;
import com.billing.security.AccessDeniedException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Supplier;

/**
 * 第五阶段专业报表查询/组装门面。
 *
 * <p>本类不写 SQL：所有金额来自既有的授权查询边界（list/aggregates），本类只负责
 * 期间/比较/TOP N/年度结构等确定性组装。这样：
 *
 * <ul>
 *   <li>不新增第二套统计实现；</li>
 *   <li>每个数字都来自当前 actor 可见集合；</li>
 *   <li>账户资金流不通过余额减法反推，只汇总可见交易。</li>
 * </ul>
 */
public final class ReportQueryService {
    /** 报表账户流/成员×分类的单次读取上限；与 10 万笔性能基线对齐。 */
    private static final int ACCOUNT_TXN_LIMIT = 100_000;

    private final FamilyFinanceService familyFinance;
    private final AuthorizedFinanceQueryService transactionQueries;
    private final TxnRepository allTransactions;
    private final CategoryService categories;
    private final Clock clock;

    public ReportQueryService(FamilyFinanceService familyFinance,
            AuthorizedFinanceQueryService transactionQueries, TxnRepository allTransactions,
            CategoryService categories, Clock clock) {
        this.familyFinance = familyFinance;
        this.transactionQueries = transactionQueries;
        this.allTransactions = allTransactions;
        this.categories = categories;
        this.clock = clock;
    }

    /** 当前数据库/连接的本地分析版本；报表缓存用它判断数据是否已变化。 */
    public AnalysisRevision analysisRevision(AccessContext actor) {
        return transactionQueries.analysisRevision(actor);
    }

    public ReportResult<ReportSummary> summary(AccessContext actor, ReportRequest request) {        DateRange range = resolveRange(actor, request);
        DateRange previous = request.comparisonRange(range);
        ReportMetadata metadata = metadata(actor, request, range, previous);
        return guarded(metadata, () -> {
            PeriodTotals totals = familyFinance.totals(actor, range);
            ReportComparison comparison = comparison(actor, request.comparison(), totals, previous);
            ReportSummary data = new ReportSummary(totals, average(totals.income(), totals.incomeCount()),
                    average(totals.expense(), totals.expenseCount()), comparison, savings(totals));
            return totals.isEmpty()
                    ? ReportResult.empty(metadata, data)
                    : ReportResult.ready(metadata, data);
        });
    }

    public ReportResult<CategoryReport> categories(AccessContext actor, ReportRequest request) {
        DateRange range = resolveRange(actor, request);
        DateRange previous = request.comparisonRange(range);
        ReportMetadata metadata = metadata(actor, request, range, previous);
        CategoryType type = request.categoryType() == null ? CategoryType.EXPENSE : request.categoryType();
        return guarded(metadata, () -> {
            Map<Long, Money> previousAmounts = previous == null ? new LinkedHashMap<>()
                    : categoryAmounts(actor, previous, type);
            List<CategoryReport.Row> rows = categoryRows(actor, range, type, previousAmounts);
            Money total = rows.stream().map(CategoryReport.Row::amount)
                    .reduce(Money.ZERO, Money::add);
            rows = applyTopN(rows, request.topN());
            rows = rows.stream().map(row -> new CategoryReport.Row(row.categoryId(), row.path(),
                    row.amount(), row.count(), Money.shareBasisPoints(row.amount(), total),
                    row.previousAmount(), row.changePercent())).toList();
            CategoryReport report = new CategoryReport(type, total, rows, request.topN() > 0);
            return total.isZero()
                    ? ReportResult.empty(metadata, report)
                    : ReportResult.ready(metadata, report);
        });
    }

    public ReportResult<MemberReport> members(AccessContext actor, ReportRequest request) {
        DateRange range = resolveRange(actor, request);
        DateRange previous = request.comparisonRange(range);
        ReportMetadata metadata = metadata(actor, request, range, previous);
        return guarded(metadata, () -> {
            Map<Long, Money> previousExpenses = previous == null ? new LinkedHashMap<>()
                    : memberExpenses(actor, previous);
            List<MemberReport.Row> rows = familyFinance.memberTotals(actor, range).stream()
                    .map(row -> {
                        Money income = Money.ofMinor(row.incomeMinor());
                        Money expense = Money.ofMinor(row.expenseMinor());
                        Money previousExpense = previousExpenses.getOrDefault(row.memberId(), Money.ZERO);
                        return new MemberReport.Row(row.memberId(), row.name(), income, expense,
                                income.subtract(expense), 0, previousExpense,
                                changePercent(expense, previousExpense));
                    }).toList();
            Money total = rows.stream().map(MemberReport.Row::expense)
                    .reduce(Money.ZERO, Money::add);
            rows = rows.stream().map(row -> new MemberReport.Row(row.memberId(), row.name(),
                    row.income(), row.expense(), row.net(), Money.shareBasisPoints(row.expense(), total),
                    row.previousExpense(), row.changePercent())).toList();
            MemberReport report = new MemberReport(total, rows);
            return rows.isEmpty() ? ReportResult.empty(metadata, report) : ReportResult.ready(metadata, report);
        });
    }

    /** 成员×一级分类交叉；只读当前 actor 可见支出，不按成员私人数据补全。 */
    public ReportResult<MemberCategoryReport> memberCategories(AccessContext actor,
            ReportRequest request) {
        DateRange range = resolveRange(actor, request);
        ReportMetadata metadata = metadata(actor, request, range, null);
        return guarded(metadata, () -> {
            TxnQuery query = TxnQuery.builder().dateRange(range.from(), range.to())
                    .types(java.util.Set.of(TxnType.EXPENSE)).includeVoided(false)
                    .pageSize(TxnQuery.MAX_PAGE_SIZE).build();
            List<TxnView> txns = transactionQueries.exportTransactions(actor, query,
                    ACCOUNT_TXN_LIMIT);
            Map<MemberCategoryKey, long[]> groups = new LinkedHashMap<>();
            Map<MemberCategoryKey, String> names = new LinkedHashMap<>();
            for (TxnView view : txns) {
                if (!view.countsInStats()) {
                    continue;
                }
                String path = view.categoryPath();
                if (path.isBlank()) {
                    continue;
                }
                String root = path.contains(" / ") ? path.substring(0, path.indexOf(" / ")) : path;
                MemberCategoryKey key = new MemberCategoryKey(view.txn().memberId(), root);
                groups.computeIfAbsent(key, ignored -> new long[2]);
                groups.get(key)[0] += view.txn().amountMinor().toMinor();
                groups.get(key)[1]++;
                names.putIfAbsent(key, view.memberNameOrUnspecified());
            }
            Money total = Money.ofMinor(groups.values().stream()
                    .mapToLong(values -> values[0]).sum());
            List<MemberCategoryReport.Row> rows = groups.entrySet().stream()
                    .map(entry -> new MemberCategoryReport.Row(entry.getKey().memberId(),
                            names.get(entry.getKey()), entry.getKey().categoryPath(),
                            Money.ofMinor(entry.getValue()[0]), entry.getValue()[1],
                            Money.shareBasisPoints(Money.ofMinor(entry.getValue()[0]), total)))
                    .sorted(Comparator.comparing(MemberCategoryReport.Row::amount).reversed()
                            .thenComparing(MemberCategoryReport.Row::memberName)
                            .thenComparing(MemberCategoryReport.Row::categoryPath))
                    .toList();
            MemberCategoryReport report = new MemberCategoryReport(total, rows);
            return rows.isEmpty() ? ReportResult.empty(metadata, report)
                    : ReportResult.ready(metadata, report);
        });
    }

    private record MemberCategoryKey(Long memberId, String categoryPath) { }

    /**
     * 结构分析：固定/弹性支出、储蓄率、消费时间分布、预算超支构成。
     *
     * <p>只读取一次当前期间的可见支出明细；固定支出只认已确认的固定账单期次，
     * 不按分类名或备注猜测。
     */
    public ReportResult<StructuralReport> structural(AccessContext actor, ReportRequest request) {
        DateRange range = resolveRange(actor, request);
        ReportMetadata metadata = metadata(actor, request, range, null);
        return guarded(metadata, () -> {
            ExpenseData data = expenseData(actor, range);
            PeriodTotals totals = familyFinance.totals(actor, range);
            StructuralReport report = new StructuralReport(
                    expenseStructure(actor, range, data, totals),
                    savings(totals),
                    timeDistribution(data, totals.expense()),
                    budgetAttribution(actor, range, data));
            boolean empty = totals.isEmpty() && data.views().isEmpty();
            return empty ? ReportResult.empty(metadata, report)
                    : ReportResult.ready(metadata, report);
        });
    }

    /**
     * 报表导出用的授权账单明细。包含当前期间可见、未作废的收入/支出/转账；
     * 转账保留在明细里但 {@code countsInStats=false}，不会混入收支统计。
     */
    public ReportResult<ReportDetailReport> details(AccessContext actor, ReportRequest request) {
        DateRange range = resolveRange(actor, request);
        ReportMetadata metadata = metadata(actor, request, range, null);
        return guarded(metadata, () -> {
            TxnQuery query = TxnQuery.builder().dateRange(range.from(), range.to())
                    .includeVoided(false).pageSize(TxnQuery.MAX_PAGE_SIZE).build();
            long visibleCount = transactionQueries.countTransactions(actor, query);
            List<TxnView> views = transactionQueries.exportTransactions(actor, query,
                    ACCOUNT_TXN_LIMIT);
            List<ReportDetailReport.Row> rows = views.stream()
                    .map(view -> new ReportDetailReport.Row(view.txn().id(),
                            view.txn().txnTime(), view.txn().txnType().label(),
                            view.txn().amountMinor(), view.accountPath(), view.categoryPath(),
                            view.memberNameOrUnspecified(),
                            view.txn().remark() == null ? "" : view.txn().remark(),
                            view.txn().status().label(), view.txn().source().label(),
                            view.countsInStats(), view.txn().importBatchId()))
                    .toList();
            boolean truncated = visibleCount > views.size();
            String note = "明细只包含当前身份可见、当前期间内、未作废的账单；"
                    + "转账保留在明细中但不计入收支统计。"
                    + (truncated ? " 明细达到 100,000 行读取上限，结果已截断。" : "");
            ReportDetailReport report = new ReportDetailReport(rows, truncated, note);
            return rows.isEmpty() ? ReportResult.empty(metadata, report)
                    : ReportResult.ready(metadata, report);
        });
    }

    private ExpenseData expenseData(AccessContext actor, DateRange range) {
        TxnQuery query = TxnQuery.builder().dateRange(range.from(), range.to())
                .types(Set.of(TxnType.EXPENSE)).includeVoided(false)
                .pageSize(TxnQuery.MAX_PAGE_SIZE).build();
        long visibleCount = transactionQueries.countTransactions(actor, query);
        List<TxnView> views = transactionQueries.exportTransactions(actor, query, ACCOUNT_TXN_LIMIT);
        return new ExpenseData(views, visibleCount, visibleCount > views.size());
    }

    private ExpenseStructureReport expenseStructure(AccessContext actor, DateRange range,
            ExpenseData data, PeriodTotals totals) {
        Map<Long, RecurringRule> rules = new LinkedHashMap<>();
        for (AuthorizedRecurringRuleView view : familyFinance.analysisRecurringRules(actor)) {
            rules.put(view.rule().id(), view.rule());
        }
        Set<Long> fixedTxnIds = new HashSet<>();
        Map<Long, Long> ruleByTxn = new LinkedHashMap<>();
        for (RecurringOccurrence occurrence : familyFinance.analysisOccurrences(actor, range)) {
            if (!occurrence.isConfirmed() || occurrence.confirmedTxnId() == null) {
                continue;
            }
            RecurringRule rule = rules.get(occurrence.ruleId());
            if (rule == null || rule.txnType() != TxnType.EXPENSE) {
                continue;
            }
            fixedTxnIds.add(occurrence.confirmedTxnId());
            ruleByTxn.put(occurrence.confirmedTxnId(), occurrence.ruleId());
        }

        Map<Long, long[]> fixedByRule = new LinkedHashMap<>();
        Map<Long, String> categoryByRule = new LinkedHashMap<>();
        long fixedCount = 0;
        long variableCount = 0;
        for (TxnView view : data.views()) {
            if (!view.countsInStats()) {
                continue;
            }
            long txnId = view.txn().id();
            if (!fixedTxnIds.contains(txnId)) {
                variableCount++;
                continue;
            }
            long ruleId = ruleByTxn.getOrDefault(txnId, 0L);
            fixedByRule.computeIfAbsent(ruleId, ignored -> new long[2]);
            fixedByRule.get(ruleId)[0] += view.txn().amountMinor().toMinor();
            fixedByRule.get(ruleId)[1]++;
            categoryByRule.putIfAbsent(ruleId, view.categoryPath());
            fixedCount++;
        }
        Money fixed = Money.ofMinor(fixedByRule.values().stream()
                .mapToLong(values -> values[0]).sum());
        Money total = totals.expense();
        Money variable = total.subtract(fixed);
        List<ExpenseStructureReport.FixedItem> items = fixedByRule.entrySet().stream()
                .map(entry -> {
                    RecurringRule rule = rules.get(entry.getKey());
                    return new ExpenseStructureReport.FixedItem(entry.getKey(),
                            rule == null ? "固定账单 #" + entry.getKey() : rule.name(),
                            categoryByRule.getOrDefault(entry.getKey(), ""),
                            Money.ofMinor(entry.getValue()[0]), entry.getValue()[1]);
                })
                .sorted(Comparator.comparing(ExpenseStructureReport.FixedItem::amount).reversed()
                        .thenComparing(ExpenseStructureReport.FixedItem::ruleName))
                .toList();
        String note = "固定支出只认已确认的固定账单期次关联的支出；其余计入统计的支出归入“弹性/非固定”支出。"
                + "未关联固定账单规则的手工支出也归入这一类——系统不能据此断定它一定是固定支出，"
                + "当前报表没有独立的“未识别”金额桶，固定 + 弹性必须等于可见支出总额。"
                + (data.truncated() ? " 可见支出达到读取上限，金额可能不完整。" : "");
        return new ExpenseStructureReport(total, fixed, variable, fixedCount, variableCount,
                Money.shareBasisPoints(fixed, total), items, data.truncated(), note);
    }

    private TimeDistributionReport timeDistribution(ExpenseData data, Money totalExpense) {
        long[][] hours = new long[24][2];
        long[][] weekdays = new long[7][2];
        long[][] monthDays = new long[31][2];
        boolean timeOfDayReliable = false;
        long sampleCount = 0;
        long weekdayAmount = 0;
        long weekendAmount = 0;
        for (TxnView view : data.views()) {
            if (!view.countsInStats()) {
                continue;
            }
            LocalDateTime time = view.txn().txnTime();
            long amount = view.txn().amountMinor().toMinor();
            hours[time.getHour()][0] += amount;
            hours[time.getHour()][1]++;
            int weekday = time.getDayOfWeek().getValue() - 1;
            weekdays[weekday][0] += amount;
            weekdays[weekday][1]++;
            monthDays[time.getDayOfMonth() - 1][0] += amount;
            monthDays[time.getDayOfMonth() - 1][1]++;
            if (time.getHour() != 0 || time.getMinute() != 0 || time.getSecond() != 0) {
                timeOfDayReliable = true;
            }
            if (weekday >= 5) {
                weekendAmount += amount;
            } else {
                weekdayAmount += amount;
            }
            sampleCount++;
        }

        List<TimeDistributionReport.Bucket> byHour = new ArrayList<>();
        for (int hour = 0; hour < 24; hour++) {
            byHour.add(bucket(String.format("%02d:00", hour), hours[hour], totalExpense));
        }
        String[] weekdayLabels = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};
        List<TimeDistributionReport.Bucket> byWeekday = new ArrayList<>();
        for (int day = 0; day < 7; day++) {
            byWeekday.add(bucket(weekdayLabels[day], weekdays[day], totalExpense));
        }
        List<TimeDistributionReport.Bucket> byMonthDay = new ArrayList<>();
        for (int day = 0; day < 31; day++) {
            byMonthDay.add(bucket((day + 1) + " 日", monthDays[day], totalExpense));
        }
        StringBuilder note = new StringBuilder("消费时间分布只统计当前身份可见、计入统计的支出。");
        if (!timeOfDayReliable) {
            note.append(" 样本时间全部为 00:00:00，小时分布可能只是导入文件缺少时间列，不能据此判断真实消费时段。");
        }
        if (data.truncated()) {
            note.append(" 可见支出达到读取上限，统计不完整。");
        }
        return new TimeDistributionReport(byHour, byWeekday, byMonthDay,
                Money.ofMinor(weekdayAmount), Money.ofMinor(weekendAmount), sampleCount,
                timeOfDayReliable, data.truncated(), note.toString());
    }

    private static TimeDistributionReport.Bucket bucket(String label, long[] values, Money total) {
        Money amount = Money.ofMinor(values[0]);
        return new TimeDistributionReport.Bucket(label, amount, values[1],
                Money.shareBasisPoints(amount, total));
    }

    private BudgetAttributionReport budgetAttribution(AccessContext actor, DateRange range,
            ExpenseData data) {
        Optional<BudgetPeriod> period = budgetPeriod(range);
        if (period.isEmpty()) {
            return new BudgetAttributionReport(false, null, null, Money.ZERO, List.of(),
                    data.truncated(), "预算超支归因只支持完整自然月或完整自然年。");
        }
        String key = budgetKey(range, period.get());
        Map<Long, Category> categoryById = new LinkedHashMap<>();
        for (Category category : categories.listAll()) {
            categoryById.put(category.id(), category);
        }
        List<BudgetUsage> usages = familyFinance.budgetUsages(actor, period.get(), key);
        List<BudgetAttributionReport.Overrun> rows = new ArrayList<>();
        Money totalOverrun = Money.ZERO;
        for (BudgetUsage usage : usages) {
            Money used = usage.used();
            if (used.toMinor() <= usage.budget().amount().toMinor()) {
                continue;
            }
            Money overrun = used.subtract(usage.budget().amount());
            totalOverrun = totalOverrun.add(overrun);
            Map<String, long[]> categoryAmounts = new LinkedHashMap<>();
            Map<Long, long[]> memberAmounts = new LinkedHashMap<>();
            Map<Long, String> memberNames = new LinkedHashMap<>();
            for (TxnView view : data.views()) {
                if (!view.countsInStats() || !withinBudgetScope(view, usage.budget(), categoryById)) {
                    continue;
                }
                String category = view.categoryParentName() != null
                        ? view.categoryParentName()
                        : view.categoryName() == null ? "未分类" : view.categoryName();
                categoryAmounts.computeIfAbsent(category, ignored -> new long[1]);
                categoryAmounts.get(category)[0] += view.txn().amountMinor().toMinor();
                long keyMember = view.txn().memberId() == null ? -1L : view.txn().memberId();
                memberAmounts.computeIfAbsent(keyMember, ignored -> new long[1]);
                memberAmounts.get(keyMember)[0] += view.txn().amountMinor().toMinor();
                memberNames.putIfAbsent(keyMember, view.memberNameOrUnspecified());
            }
            rows.add(new BudgetAttributionReport.Overrun(usage.budget().id(),
                    usage.budget().isTotal() ? "总预算" : usage.categoryPath(),
                    usage.budget().amount(), used, overrun,
                    contributions(categoryAmounts, used),
                    memberContributions(memberAmounts, memberNames, used)));
        }
        rows.sort(Comparator.comparing(BudgetAttributionReport.Overrun::overrun).reversed()
                .thenComparing(BudgetAttributionReport.Overrun::name));
        String note = "按超支预算范围内实际可见支出的构成展示，占比按已用金额计算；"
                + "这是解释性视图，不表示因果归因。"
                + (data.truncated() ? " 可见支出达到读取上限，归因不完整。" : "");
        return new BudgetAttributionReport(true, period.get(), key, totalOverrun, rows,
                data.truncated(), note);
    }

    private static boolean withinBudgetScope(TxnView view, Budget budget,
            Map<Long, Category> categoryById) {
        if (budget.categoryId() == null) {
            return true;
        }
        if (view.txn().categoryId() == null) {
            return false;
        }
        Category txnCategory = categoryById.get(view.txn().categoryId());
        return txnCategory != null && txnCategory.belongsTo(budget.categoryId());
    }

    private static List<BudgetAttributionReport.Contribution> contributions(
            Map<String, long[]> amounts, Money used) {
        return amounts.entrySet().stream()
                .map(entry -> new BudgetAttributionReport.Contribution(entry.getKey(),
                        Money.ofMinor(entry.getValue()[0]),
                        Money.shareBasisPoints(Money.ofMinor(entry.getValue()[0]), used)))
                .sorted(Comparator.comparing(BudgetAttributionReport.Contribution::spent).reversed()
                        .thenComparing(BudgetAttributionReport.Contribution::name))
                .toList();
    }

    private static List<BudgetAttributionReport.Contribution> memberContributions(
            Map<Long, long[]> amounts, Map<Long, String> names, Money used) {
        return amounts.entrySet().stream()
                .map(entry -> new BudgetAttributionReport.Contribution(
                        names.getOrDefault(entry.getKey(), "未指定"),
                        Money.ofMinor(entry.getValue()[0]),
                        Money.shareBasisPoints(Money.ofMinor(entry.getValue()[0]), used)))
                .sorted(Comparator.comparing(BudgetAttributionReport.Contribution::spent).reversed()
                        .thenComparing(BudgetAttributionReport.Contribution::name))
                .toList();
    }

    private static SavingsReport savings(PeriodTotals totals) {
        Money income = totals.income();
        Money expense = totals.expense();
        Money savings = income.subtract(expense);
        if (income.isPositive()) {
            return new SavingsReport(income, expense, savings,
                    Money.shareBasisPoints(savings, income), true,
                    "储蓄率 = 结余 / 收入；按当前身份可见数据计算。");
        }
        return new SavingsReport(income, expense, savings, 0, false,
                "本期没有收入，不计算储蓄率；不把 0 收入写成 0% 或 100%。");
    }

    private record ExpenseData(List<TxnView> views, long visibleCount, boolean truncated) { }

    public ReportResult<AccountFlowReport> accountFlows(AccessContext actor, ReportRequest request) {
        DateRange range = resolveRange(actor, request);
        ReportMetadata metadata = metadata(actor, request, range, null);
        return guarded(metadata, () -> {
            List<AccountFlowReport.Row> rows = accountFlowRows(actor, range);
            AccountFlowReport report = new AccountFlowReport(rows);
            return rows.isEmpty() ? ReportResult.empty(metadata, report) : ReportResult.ready(metadata, report);
        });
    }

    public ReportResult<BudgetVarianceReport> budgetVariance(AccessContext actor,
            ReportRequest request) {
        DateRange range = resolveRange(actor, request);
        ReportMetadata metadata = metadata(actor, request, range, null);
        Optional<BudgetPeriod> period = budgetPeriod(range);
        if (period.isEmpty()) {
            return ReportResult.insufficient(metadata,
                    "预算偏差只支持完整自然月或完整自然年；当前为自定义/跨期范围。");
        }
        return guarded(metadata, () -> {
            BudgetVarianceReport report = budgetReport(actor, period.get(), budgetKey(range, period.get()));
            return report.rows().isEmpty()
                    ? ReportResult.empty(metadata, report)
                    : ReportResult.ready(metadata, report);
        });
    }

    public ReportResult<AnnualReport> annual(AccessContext actor, ReportRequest request) {
        DateRange selected = resolveRange(actor, request);
        int year = selected.from().getYear();
        // 年度页签必须始终是完整自然年；不能把“本月”的 totals 与全年 12 月混在一起。
        DateRange range = DateRange.ofYear(year);
        DateRange previous = request.comparison() == ComparisonMode.NONE ? null
                : DateRange.ofYear(year - 1);
        ReportMetadata metadata = metadata(actor, request, range, previous);
        return guarded(metadata, () -> {
            PeriodTotals totals = familyFinance.totals(actor, range);
            ReportSummary summary = new ReportSummary(totals,
                    average(totals.income(), totals.incomeCount()),
                    average(totals.expense(), totals.expenseCount()),
                    comparison(actor, request.comparison(), totals, previous), savings(totals));
            List<AnnualReport.MonthRow> months = new ArrayList<>();
            for (int month = 1; month <= 12; month++) {
                DateRange monthRange = DateRange.ofMonth(LocalDate.of(year, month, 1));
                months.add(new AnnualReport.MonthRow(month + " 月",
                        familyFinance.totals(actor, monthRange)));
            }
            CategoryReport expense = categoryReport(actor, range, CategoryType.EXPENSE,
                    request.topN(), previous);
            CategoryReport income = categoryReport(actor, range, CategoryType.INCOME,
                    request.topN(), previous);
            MemberReport members = memberReport(actor, range, previous);
            AccountFlowReport accounts = new AccountFlowReport(accountFlowRows(actor, range));
            BudgetVarianceReport budget = budgetReport(actor, BudgetPeriod.YEAR, Integer.toString(year));
            AnnualReport report = new AnnualReport(year, summary, months, expense, income,
                    members, accounts, budget);
            return totals.isEmpty() ? ReportResult.empty(metadata, report) : ReportResult.ready(metadata, report);
        });
    }

    private CategoryReport categoryReport(AccessContext actor, DateRange range, CategoryType type,
            int topN, DateRange previous) {
        Map<Long, Money> previousAmounts = previous == null ? new LinkedHashMap<>()
                : categoryAmounts(actor, previous, type);
        List<CategoryReport.Row> rows = categoryRows(actor, range, type, previousAmounts);
        Money total = rows.stream().map(CategoryReport.Row::amount).reduce(Money.ZERO, Money::add);
        rows = applyTopN(rows, topN).stream().map(row -> new CategoryReport.Row(row.categoryId(),
                row.path(), row.amount(), row.count(), Money.shareBasisPoints(row.amount(), total),
                row.previousAmount(), row.changePercent())).toList();
        return new CategoryReport(type, total, rows, topN > 0);
    }

    private MemberReport memberReport(AccessContext actor, DateRange range, DateRange previous) {
        Map<Long, Money> previousExpenses = previous == null ? new LinkedHashMap<>()
                : memberExpenses(actor, previous);
        List<MemberReport.Row> rows = familyFinance.memberTotals(actor, range).stream()
                .map(row -> new MemberReport.Row(row.memberId(), row.name(),
                        Money.ofMinor(row.incomeMinor()), Money.ofMinor(row.expenseMinor()),
                        Money.ofMinor(row.incomeMinor() - row.expenseMinor()), 0,
                        previousExpenses.getOrDefault(row.memberId(), Money.ZERO),
                        changePercent(Money.ofMinor(row.expenseMinor()),
                                previousExpenses.getOrDefault(row.memberId(), Money.ZERO))))
                .toList();
        Money total = rows.stream().map(MemberReport.Row::expense).reduce(Money.ZERO, Money::add);
        rows = rows.stream().map(row -> new MemberReport.Row(row.memberId(), row.name(),
                row.income(), row.expense(), row.net(), Money.shareBasisPoints(row.expense(), total),
                row.previousExpense(), row.changePercent())).toList();
        return new MemberReport(total, rows);
    }

    private List<CategoryReport.Row> categoryRows(AccessContext actor, DateRange range,
            CategoryType type, Map<Long, Money> previousAmounts) {
        List<CategoryReport.Row> rows = new ArrayList<>();
        for (var row : familyFinance.categoryTotals(actor, range,
                type == CategoryType.INCOME ? TxnType.INCOME : TxnType.EXPENSE)) {
            long id = Long.parseLong(row.key());
            Money amount = Money.ofMinor(row.firstMinor());
            rows.add(new CategoryReport.Row(id, categories.pathOf(id), amount, row.secondOrCount(),
                    0, previousAmounts.getOrDefault(id, Money.ZERO),
                    changePercent(amount, previousAmounts.getOrDefault(id, Money.ZERO))));
        }
        rows.sort(Comparator.comparing(CategoryReport.Row::amount).reversed()
                .thenComparingLong(CategoryReport.Row::categoryId));
        return rows;
    }

    private List<CategoryReport.Row> applyTopN(List<CategoryReport.Row> rows, int topN) {
        if (topN <= 0 || rows.size() <= topN) {
            return rows;
        }
        List<CategoryReport.Row> result = new ArrayList<>(rows.subList(0, topN));
        Money otherAmount = Money.ZERO;
        Money otherPrevious = Money.ZERO;
        long otherCount = 0;
        for (CategoryReport.Row row : rows.subList(topN, rows.size())) {
            otherAmount = otherAmount.add(row.amount());
            otherPrevious = otherPrevious.add(row.previousAmount());
            otherCount += row.count();
        }
        result.add(new CategoryReport.Row(0, "其他 " + (rows.size() - topN) + " 项",
                otherAmount, otherCount, 0, otherPrevious,
                changePercent(otherAmount, otherPrevious)));
        return result;
    }

    private Map<Long, Money> categoryAmounts(AccessContext actor, DateRange range, CategoryType type) {
        Map<Long, Money> map = new LinkedHashMap<>();
        familyFinance.categoryTotals(actor, range,
                        type == CategoryType.INCOME ? TxnType.INCOME : TxnType.EXPENSE)
                .forEach(row -> map.put(Long.parseLong(row.key()), Money.ofMinor(row.firstMinor())));
        return map;
    }

    private Map<Long, Money> memberExpenses(AccessContext actor, DateRange range) {
        Map<Long, Money> map = new LinkedHashMap<>();
        familyFinance.memberTotals(actor, range)
                .forEach(row -> map.put(row.memberId(), Money.ofMinor(row.expenseMinor())));
        return map;
    }

    private List<AccountFlowReport.Row> accountFlowRows(AccessContext actor, DateRange range) {
        List<AccountFlowReport.Row> rows = new ArrayList<>();
        for (Account account : familyFinance.accounts(actor, false)) {
            TxnQuery query = TxnQuery.builder().accountId(account.id())
                    .dateRange(range.from(), range.to()).includeVoided(false)
                    .pageSize(TxnQuery.MAX_PAGE_SIZE).build();
            List<TxnView> txns = transactionQueries.exportTransactions(actor, query, ACCOUNT_TXN_LIMIT);
            long visibleCount = transactionQueries.countTransactions(actor, query);
            long allCount = allTransactions.count(query);
            boolean truncated = visibleCount > txns.size();
            boolean periodComplete = allCount == visibleCount && !truncated;
            Money income = Money.ZERO;
            Money expense = Money.ZERO;
            Money transferIn = Money.ZERO;
            Money transferOut = Money.ZERO;
            Money adjustment = Money.ZERO;
            for (TxnView view : txns) {
                Txn txn = view.txn();
                if (view.countsInStats()) {
                    if (txn.txnType() == TxnType.INCOME) {
                        income = income.add(txn.amountMinor());
                    } else if (txn.txnType() == TxnType.EXPENSE) {
                        expense = expense.add(txn.amountMinor());
                    }
                } else if (view.excludeFromStats()) {
                    adjustment = adjustment.add(Money.ofMinor(
                            txn.signedAmountMinorFor(account.id())));
                }
                if (txn.txnType() == TxnType.TRANSFER) {
                    if (txn.accountId() == account.id()) {
                        transferOut = transferOut.add(txn.amountMinor());
                    } else if (txn.targetAccountId() != null
                            && txn.targetAccountId() == account.id()) {
                        transferIn = transferIn.add(txn.amountMinor());
                    }
                }
            }
            String note;
            if (truncated) {
                note = "可见流水达到读取上限，金额不完整；不能用于完整账户对账。";
            } else if (!periodComplete) {
                note = "本期间存在当前身份不可见的交易；报表只统计可见流水，不能用于完整账户对账。";
            } else {
                note = "当前身份可见流水覆盖本账户本期间全部正常交易；当前余额仍不是本期期末余额。";
            }
            rows.add(new AccountFlowReport.Row(account.id(), account.name(),
                    account.type().label(), income, expense, transferIn, transferOut, adjustment,
                    visibleCount, account.balanceMinor(), periodComplete, truncated, note));
        }
        return rows;
    }

    private BudgetVarianceReport budgetReport(AccessContext actor, BudgetPeriod period, String key) {
        List<BudgetUsage> usages = familyFinance.budgetUsages(actor, period, key);
        List<BudgetVarianceReport.Row> rows = usages.stream().map(usage -> {
            Budget budget = usage.budget();
            Money variance = budget.amount().subtract(usage.used());
            return new BudgetVarianceReport.Row(budget.id(),
                    budget.isTotal() ? "总预算" : usage.categoryPath(), budget.amount(),
                    usage.used(), usage.remaining(), usage.ratioBasisPoints(), usage.level(),
                    variance, usage.used().toMinor() > budget.amount().toMinor());
        }).toList();
        boolean hasTotal = usages.stream().anyMatch(usage -> usage.budget().isTotal());
        List<BudgetUsage> basis = hasTotal
                ? usages.stream().filter(usage -> usage.budget().isTotal()).toList()
                : usages;
        Money totalBudget = basis.stream().map(usage -> usage.budget().amount())
                .reduce(Money.ZERO, Money::add);
        Money totalUsed = basis.stream().map(BudgetUsage::used).reduce(Money.ZERO, Money::add);
        return new BudgetVarianceReport(period, key, totalBudget, totalUsed,
                totalBudget.subtract(totalUsed), rows);
    }

    private Optional<BudgetPeriod> budgetPeriod(DateRange range) {
        if (range.equals(DateRange.ofMonth(range.from()))) {
            return Optional.of(BudgetPeriod.MONTH);
        }
        if (range.equals(DateRange.ofYear(range.from().getYear()))) {
            return Optional.of(BudgetPeriod.YEAR);
        }
        return Optional.empty();
    }

    private String budgetKey(DateRange range, BudgetPeriod period) {
        return period == BudgetPeriod.MONTH ? YearMonth.from(range.from()).toString()
                : Integer.toString(range.from().getYear());
    }

    private ReportComparison comparison(AccessContext actor, ComparisonMode mode,
            PeriodTotals current, DateRange previousRange) {
        if (mode == ComparisonMode.NONE || previousRange == null) {
            return ReportComparison.none(current);
        }
        PeriodTotals previous = familyFinance.totals(actor, previousRange);
        Money incomeDelta = current.income().subtract(previous.income());
        Money expenseDelta = current.expense().subtract(previous.expense());
        Money netDelta = current.net().subtract(previous.net());
        boolean bothEmpty = current.isEmpty() && previous.isEmpty();
        boolean zeroBase = previous.income().isZero() && previous.expense().isZero()
                && !current.isEmpty();
        return new ReportComparison(mode, previousRange, current, previous, incomeDelta,
                expenseDelta, netDelta, changePercent(current.income(), previous.income()),
                changePercent(current.expense(), previous.expense()),
                changePercent(current.net(), previous.net()),
                bothEmpty ? ReportComparison.Availability.NO_DATA
                        : zeroBase ? ReportComparison.Availability.ZERO_BASE
                        : ReportComparison.Availability.AVAILABLE,
                bothEmpty ? "比较期与当前期都没有数据"
                        : zeroBase ? "比较期基数为 0，不计算百分比"
                        : "百分比仅在非负、非零基数上计算");
    }

    private static OptionalInt changePercent(Money current, Money previous) {
        if (previous.isZero() || previous.isNegative()) {
            return OptionalInt.empty();
        }
        return OptionalInt.of(Money.sharePercent(current.subtract(previous), previous));
    }

    private static Money average(Money total, long count) {
        return count == 0 ? Money.ZERO : Money.ofMinor(total.toMinor() / count);
    }

    private ReportMetadata metadata(AccessContext actor, ReportRequest request, DateRange range,
            DateRange comparisonRange) {
        return new ReportMetadata(request.type(), request.type().label(), range, comparisonRange,
                LocalDateTime.now(clock).withNano(0), actor.identityId(), actor.memberId(),
                "本报表仅包含当前身份有权查看的数据。",
                "正常账单；作废、转账、余额调整不计入收支；金额按整数分计算。");
    }

    private DateRange resolveRange(AccessContext actor, ReportRequest request) {
        java.util.Objects.requireNonNull(actor, "actor");
        return request.range(LocalDate.now(clock));
    }

    private <T> ReportResult<T> guarded(ReportMetadata metadata, Supplier<ReportResult<T>> work) {
        try {
            return work.get();
        } catch (AccessDeniedException denied) {
            return ReportResult.noPermission(metadata);
        } catch (RuntimeException failure) {
            return ReportResult.failed(metadata, "报表读取失败，数据没有被修改。");
        }
    }
}
