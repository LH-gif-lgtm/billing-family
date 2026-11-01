package com.billing.service;

import com.billing.domain.Account;
import com.billing.domain.AccountStat;
import com.billing.domain.AccountType;
import com.billing.domain.Category;
import com.billing.domain.CategoryStat;
import com.billing.domain.CategoryType;
import com.billing.domain.DateRange;
import com.billing.domain.MemberStat;
import com.billing.domain.Money;
import com.billing.domain.PeriodTotals;
import com.billing.domain.TrendPoint;
import com.billing.domain.TxnType;
import com.billing.infra.BusinessException;
import com.billing.repository.AccountRepository;
import com.billing.repository.CategoryRepository;
import com.billing.repository.MemberRepository;
import com.billing.repository.StatsQueries;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 报表业务（P-18 财务分析、P-02 总览的图表数据）。
 *
 * <h2>本类只做一件事：把聚合结果翻译成"带名字的报表行"</h2>
 * 所有金额都由 {@link StatsQueries} 算出（口径在那里统一），本类负责补上分类路径、
 * 成员名、账户名这些显示信息，并把"数据库里没有的日期"补成 0——
 * 趋势图上缺一天会让折线连成直线，看起来像"那天没有消费"，其实是"那天真的没有消费"，
 * 两者在用户眼里完全不同，所以数据点必须补齐。
 *
 * <p>本类<b>不包含任何 SQL</b>（架构测试 T-Arch-03/10 都盯着这一点）：
 * 报表口径一旦散落，用户就会看到"总览说 3000、报表说 3800"，而他没有任何办法判断谁对。
 *
 * <p><b>历史/测试专用：</b>本类不接收 {@code AccessContext}，不能用于生产报表。
 * 第五阶段新代码必须走 {@code FamilyFinanceService} / {@code AuthorizedFamilyFinanceRepository}。
 */
public final class ReportService {

    private static final Logger log = LoggerFactory.getLogger(ReportService.class);

    /** 未指定成员的账单在报表里的名称（BR-601：成员可空，归入"未指定"而不是伪造一个成员）。 */
    public static final String UNSPECIFIED_MEMBER = "未指定";

    private final StatsQueries stats;
    private final CategoryRepository categories;
    private final AccountRepository accounts;
    private final MemberRepository members;

    public ReportService(StatsQueries stats, CategoryRepository categories,
                         AccountRepository accounts, MemberRepository members) {
        this.stats = stats;
        this.categories = categories;
        this.accounts = accounts;
        this.members = members;
    }

    // =====================================================================
    // 月度
    // =====================================================================

    /** 区间内的收支合计（统计口径）。 */
    public PeriodTotals totals(DateRange range) {
        return stats.periodTotals(range);
    }

    /** 某个月的收支合计。 */
    public PeriodTotals monthTotals(LocalDate anyDayInMonth) {
        return stats.periodTotals(DateRange.ofMonth(anyDayInMonth));
    }

    /** 某个月的收支合计（{@code 2026-09} 形式的键）。 */
    public PeriodTotals monthTotals(String periodKey) {
        return stats.periodTotals(DateRange.ofMonth(periodKey));
    }

    public PeriodTotals yearTotals(int year) {
        return stats.periodTotals(DateRange.ofYear(year));
    }

    // =====================================================================
    // 分类
    // =====================================================================

    /** 分类金额排行（按一级分类归并，含占比）。 */
    public List<CategoryStat> categoryStats(DateRange range, CategoryType type) {
        Map<Long, String> paths = categoryPaths();
        List<StatsQueries.CategoryAmount> rows = type == CategoryType.INCOME
                ? stats.incomeCategoryTotals(range)
                : stats.expenseCategoryTotals(range);
        List<CategoryStat> list = new ArrayList<>();
        for (StatsQueries.CategoryAmount row : rows) {
            list.add(new CategoryStat(row.categoryId(),
                    paths.getOrDefault(row.categoryId(), "（分类已不存在）"), type, row.amount(),
                    row.count()));
        }
        return list;
    }

    /** 某个一级分类下的二级明细（分类报表下钻）。 */
    public List<CategoryStat> childCategoryStats(DateRange range, long parentCategoryId) {
        Map<Long, String> paths = categoryPaths();
        List<CategoryStat> list = new ArrayList<>();
        for (StatsQueries.CategoryAmount row : stats.expenseChildrenTotals(range, parentCategoryId)) {
            list.add(new CategoryStat(row.categoryId(),
                    paths.getOrDefault(row.categoryId(), "（分类已不存在）"), CategoryType.EXPENSE,
                    row.amount(), row.count()));
        }
        return list;
    }

    /** 分类金额合计（占比的分母）。 */
    public Money categoryTotal(List<CategoryStat> list) {
        Money total = Money.ZERO;
        for (CategoryStat stat : list) {
            total = total.add(stat.amount());
        }
        return total;
    }

    // =====================================================================
    // 趋势
    // =====================================================================

    /**
     * 按天趋势（区间内<b>每一天都有数据点</b>，没有账单的那天是 0）。
     *
     * <p>补零不是"美化"：缺失的点会让折线把两天连起来，看起来像"中间那天没花钱"，
     * 而"那天确实是 0"和"那天没有数据"在图上必须能分辨。
     */
    public List<TrendPoint> dailyTrend(DateRange range) {
        Map<String, long[]> buckets = bucketMap(stats.dailyTotals(range));
        List<TrendPoint> points = new ArrayList<>();
        for (LocalDate day : range.eachDay()) {
            points.add(pointOf(day.toString(), day.getDayOfMonth() + " 日", buckets));
        }
        return points;
    }

    /** 按月趋势（区间内<b>每个月都有数据点</b>）。 */
    public List<TrendPoint> monthlyTrend(DateRange range) {
        Map<String, long[]> buckets = bucketMap(stats.monthlyTotals(range));
        List<TrendPoint> points = new ArrayList<>();
        for (String monthKey : range.monthKeys()) {
            points.add(pointOf(monthKey, monthKey, buckets));
        }
        return points;
    }

    /** 某一年的 12 个月（年度报表固定 12 个点，缺的月份为 0）。 */
    public List<TrendPoint> yearlyTrend(int year) {
        Map<String, long[]> buckets = bucketMap(stats.monthlyTotals(DateRange.ofYear(year)));
        List<TrendPoint> points = new ArrayList<>();
        for (int month = 1; month <= 12; month++) {
            String key = String.format("%04d-%02d", year, month);
            points.add(pointOf(key, month + " 月", buckets));
        }
        return points;
    }

    /** 近 N 个月（含本月）的月度趋势。 */
    public List<TrendPoint> recentMonthsTrend(LocalDate today, int months) {
        int span = Math.max(1, months);
        LocalDate firstMonth = today.withDayOfMonth(1).minusMonths(span - 1L);
        return monthlyTrend(new DateRange(firstMonth, today));
    }

    private Map<String, long[]> bucketMap(List<StatsQueries.BucketAmount> buckets) {
        Map<String, long[]> map = new LinkedHashMap<>();
        for (StatsQueries.BucketAmount bucket : buckets) {
            long[] values = map.computeIfAbsent(bucket.bucket(), key -> new long[2]);
            if (bucket.type() == TxnType.INCOME) {
                values[0] += bucket.amount().toMinor();
            } else if (bucket.type() == TxnType.EXPENSE) {
                values[1] += bucket.amount().toMinor();
            }
        }
        return map;
    }

    private static TrendPoint pointOf(String bucketKey, String label, Map<String, long[]> buckets) {
        long[] values = buckets.get(bucketKey);
        if (values == null) {
            return TrendPoint.empty(label);
        }
        return TrendPoint.of(label, Money.ofMinor(values[0]), Money.ofMinor(values[1]));
    }

    // =====================================================================
    // 账户（含转账与余额调整——"钱去哪了"）
    // =====================================================================

    /**
     * 账户维度的资金变化。
     *
     * <p>{@code openingBalance} 由"当前余额 − 本期净变化"反推，因此报表里的
     * "期初 + 变化 = 期末"永远成立，用户可以用它对账。
     */
    public List<AccountStat> accountStats(DateRange range) {
        Map<Long, Account> byId = new LinkedHashMap<>();
        for (Account account : accounts.findAll()) {
            byId.put(account.id(), account);
        }
        List<AccountStat> list = new ArrayList<>();
        for (StatsQueries.AccountFlows flows : stats.accountFlows(range)) {
            Account account = byId.get(flows.accountId());
            if (account == null) {
                continue;
            }
            list.add(new AccountStat(account.id(), account.name(), account.type(),
                    account.balanceMinor(), flows.income(), flows.expense(), flows.transferIn(),
                    flows.transferOut(), flows.adjustment(), flows.count()));
        }
        return list;
    }

    /** 账户维度的资金变化（单个账户）。 */
    public AccountStat accountStat(DateRange range, long accountId) {
        return accountStats(range).stream()
                .filter(stat -> stat.accountId() == accountId)
                .findFirst()
                .orElseThrow(() -> new BusinessException("找不到该账户。", "请刷新账户列表后重试。"));
    }

    /** 账户类型的中文名（报表展示）。 */
    public static String typeLabel(AccountType type) {
        return type.label();
    }

    // =====================================================================
    // 成员（BR-606）
    // =====================================================================

    /** 成员收支排行（未指定成员的账单归入"未指定"，占一行而不是被丢掉）。 */
    public List<MemberStat> memberStats(DateRange range) {
        Map<Long, String> names = new LinkedHashMap<>();
        members.findAll().forEach(member -> names.put(member.id(), member.name()));
        List<MemberStat> list = new ArrayList<>();
        for (StatsQueries.MemberAmount amount : stats.memberTotals(range)) {
            String name = amount.memberId() == null
                    ? UNSPECIFIED_MEMBER
                    : names.getOrDefault(amount.memberId(), "（成员已删除）");
            list.add(new MemberStat(amount.memberId(), name, amount.income(), amount.expense(),
                    amount.count()));
        }
        return list;
    }

    /** 成员收支合计（占比的分母）。 */
    public Money memberExpenseTotal(List<MemberStat> list) {
        Money total = Money.ZERO;
        for (MemberStat stat : list) {
            total = total.add(stat.expense());
        }
        return total;
    }

    // =====================================================================
    // 内部
    // =====================================================================

    /** 分类 id → 显示路径（一次读全表，避免报表里每条记录查一次）。 */
    private Map<Long, String> categoryPaths() {
        Map<Long, Category> byId = new LinkedHashMap<>();
        for (Category category : categories.findAll()) {
            byId.put(category.id(), category);
        }
        Map<Long, String> paths = new LinkedHashMap<>();
        for (Category category : byId.values()) {
            if (category.parentId() == null) {
                paths.put(category.id(), category.name());
            } else {
                Category parent = byId.get(category.parentId());
                paths.put(category.id(),
                        parent == null ? category.name() : parent.name() + " / " + category.name());
            }
        }
        return paths;
    }
}
