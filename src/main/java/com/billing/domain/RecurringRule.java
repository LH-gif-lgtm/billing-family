package com.billing.domain;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 固定账单规则（对应表 {@code recurring_rule}）—— 房租、宽带、房贷这类周期性的账单。
 *
 * <p>它<b>不直接产生账单</b>：到期只生成"待确认草稿"（{@link RecurringOccurrence}），
 * 用户确认后才入账（BR-802）。规则里存的是"预填值"——确认时可以改金额与时间，
 * 因为实际情况常常不同（水电费每月不等，BR-805）。
 *
 * <h2>到期日锚点（BR-807/808）—— 本类最容易写错的地方</h2>
 * 月租从 1 月 31 日开始，正确的到期日是
 * <pre>1/31 → 2/28 → 3/31</pre>
 * 而不是 {@code 1/31 → 2/28 → 3/28}。差别在于"下一期"是怎么算出来的：
 * <ul>
 *   <li><b>错误做法</b>：把上一期结果加一个月。2/28 加一个月就是 3/28，日期被永久裁剪掉了；</li>
 *   <li><b>正确做法</b>（本类采用的）：始终用 {@code startDate} 加 N 个周期得到第 N 期。
 *       锚点（31 号）永远来自 {@code startDate}，中间月份被裁剪只是那一期的显示结果。</li>
 * </ul>
 * 因此本类<b>没有任何"上一期 + 1 个周期"的算法</b>：{@link #occurrenceAt(int)} 永远从
 * {@code startDate} 出发，{@link #nextDueAfter(LocalDate)} 也是"先求出这是第几期，再取下一期"。
 * 每年 2 月 29 日同理：闰年起、非闰年落到 2/28，再回到闰年仍是 2/29。
 */
public record RecurringRule(
        Long id,
        String name,
        TxnType txnType,
        Money amount,
        long accountId,
        Long categoryId,
        Long memberId,
        RecurrenceFrequency frequency,
        int intervalCount,
        LocalDate startDate,
        LocalDate endDate,
        LocalDate nextDueDate,
        RecurringStatus status,
        String remark,
        java.time.LocalDateTime createdAt,
        java.time.LocalDateTime updatedAt) {

    /** 间隔上限（与数据库 CHECK 一致）。 */
    public static final int MAX_INTERVAL = 99;

    /** 规则名称上限（与数据库 CHECK 一致；比账户/分类名长，因为"每月房租（东湖公寓）"这类需要写明）。 */
    public static final int MAX_NAME_LENGTH = 60;

    public RecurringRule {
        Objects.requireNonNull(name, "规则名称不能为空");
        Objects.requireNonNull(txnType, "账单类型不能为空");
        Objects.requireNonNull(amount, "金额不能为空");
        Objects.requireNonNull(frequency, "重复频率不能为空");
        Objects.requireNonNull(startDate, "开始日期不能为空");
        Objects.requireNonNull(status, "状态不能为空");
        if (!amount.isPositive()) {
            throw new DomainException("固定账单金额必须大于 0");
        }
        if (intervalCount < 1 || intervalCount > MAX_INTERVAL) {
            throw new DomainException(String.format("重复间隔应在 1 ~ %d 之间", MAX_INTERVAL));
        }
        if (endDate != null && endDate.isBefore(startDate)) {
            throw new DomainException("结束日期不能早于开始日期");
        }
        if (txnType == TxnType.TRANSFER) {
            throw new DomainException("固定账单只支持支出与收入，暂不支持周期性转账");
        }
        if (txnType == TxnType.EXPENSE && categoryId == null) {
            throw new DomainException("支出类型的固定账单必须选择分类");
        }
    }

    /** 新建规则，首期到期日即开始日期。 */
    public static RecurringRule create(String name, TxnType txnType, Money amount, long accountId,
                                       Long categoryId, Long memberId, RecurrenceFrequency frequency,
                                       int intervalCount, LocalDate startDate, LocalDate endDate,
                                       String remark) {
        return new RecurringRule(null, name, txnType, amount, accountId, categoryId, memberId,
                frequency, intervalCount, startDate, endDate, startDate, RecurringStatus.ACTIVE,
                remark, null, null);
    }

    // =====================================================================
    // 到期日推算（BR-807/808）
    // =====================================================================

    /**
     * 第 {@code index} 期到期日（{@code 0} 表示首期 = {@code startDate}）。
     *
     * <p>永远从 {@code startDate} 推算，因此锚点不会随中间月份被裁剪而漂移。
     * {@code LocalDate.plusMonths/plusYears} 自身就带"超出当月天数则取当月最后一天"的语义，
     * 正好是我们要的规则（1/31 → 2/28、2/29 → 2/28）。
     */
    public LocalDate occurrenceAt(int index) {
        if (index <= 0) {
            return startDate;
        }
        long steps = (long) index * intervalCount;
        return switch (frequency) {
            case DAILY -> startDate.plusDays(steps);
            case WEEKLY -> startDate.plusWeeks(steps);
            case MONTHLY -> startDate.plusMonths(steps);
            case YEARLY -> startDate.plusYears(steps);
        };
    }

    /**
     * 第一个不早于 {@code date} 的期次序号。
     *
     * <p>先把"这段跨度里大致有幾期"估出来，再向两侧微调一两期。估算而不是从 0 开始数，
     * 是因为一个放了两年的"每天"规则有两千多期，逐期数虽然也能算对，但没必要。
     */
    public int indexAtOrAfter(LocalDate date) {
        long span = switch (frequency) {
            case DAILY -> ChronoUnit.DAYS.between(startDate, date);
            case WEEKLY -> ChronoUnit.WEEKS.between(startDate, date);
            case MONTHLY -> ChronoUnit.MONTHS.between(startDate, date);
            case YEARLY -> ChronoUnit.YEARS.between(startDate, date);
        };
        int index = (int) Math.max(0L, span / intervalCount);
        while (index > 0 && occurrenceAt(index).isAfter(date)) {
            index--;
        }
        while (occurrenceAt(index).isBefore(date)) {
            index++;
        }
        return index;
    }

    /**
     * {@code dueDate} 的下一期到期日。
     *
     * <p>刻意不写成 {@code dueDate.plusMonths(interval)}——那样 1/31 会漂成 3/28（见类注释）。
     */
    public LocalDate nextDueAfter(LocalDate dueDate) {
        return occurrenceAt(indexAtOrAfter(dueDate) + 1);
    }

    /** 下一期（相对规则保存的 {@code nextDueDate}）。 */
    public LocalDate nextDueAfterCurrent() {
        return nextDueAfter(nextDueDate);
    }

    /**
     * 从 {@code nextDueDate} 起、到 {@code until}（含）为止的到期日，最多 {@code maxCount} 条。
     *
     * <p>这一条方法同时承载 BR-809（暂停期间不生成）与 BR-810（单轮上限）：
     * 上限用参数表达，调用方决定"最多补几期"，超出部分由
     * {@link #countDueUntil(LocalDate)} 报数给用户。
     */
    public List<LocalDate> dueDatesUntil(LocalDate until, int maxCount) {
        List<LocalDate> dates = new ArrayList<>();
        if (maxCount <= 0) {
            return dates;
        }
        LocalDate due = nextDueDate;
        while (!due.isAfter(until) && dates.size() < maxCount) {
            if (endDate != null && due.isAfter(endDate)) {
                break;
            }
            dates.add(due);
            due = nextDueAfter(due);
        }
        return dates;
    }

    /**
     * 到 {@code until}（含）为止尚未生成的期数（BR-810 的"还有 N 期未生成"）。
     *
     * <p><b>关键点：{@code until} 通常不是到期日。</b>
     * {@code indexAtOrAfter} 给的是"**在 date 当天或之后**的第一次期次"，
     * 因此当 until 落在两期之间时（例如每月 5 号到期、今天是 24 号），
     * 它返回的是**下一期**的下标——直接拿来相减会多算一期，
     * 用户每次刷新都会看到"还有 1 期未生成"而实际上已经全部生成完了。
     * 所以这里必须把落在 limit 之后的那一期拉回来。
     */
    public int countDueUntil(LocalDate until) {
        LocalDate limit = endDate != null && until.isAfter(endDate) ? endDate : until;
        if (limit.isBefore(nextDueDate)) {
            return 0;
        }
        int first = indexAtOrAfter(nextDueDate);
        int last = indexAtOrAfter(limit);
        if (occurrenceAt(last).isAfter(limit)) {
            last--;                       // limit 落在两期之间：退回到 limit 之内的那一期
        }
        if (endDate != null) {
            while (last >= first && occurrenceAt(last).isAfter(endDate)) {
                last--;                   // 结束日期之后的不算未生成
            }
        }
        return Math.max(0, last - first + 1);
    }

    /** 前 {@code count} 期预览（P-16 新建规则时展示"接下来的到期日"）。 */
    public List<LocalDate> upcomingDates(int count) {
        List<LocalDate> dates = new ArrayList<>();
        LocalDate due = nextDueDate;
        while (dates.size() < count) {
            if (endDate != null && due.isAfter(endDate)) {
                break;
            }
            dates.add(due);
            due = nextDueAfter(due);
        }
        return dates;
    }

    /** 结束日期是否已经过完（BR-813：到达后自动置为已结束）。 */
    public boolean isFinishedAt(LocalDate today) {
        return endDate != null && today.isAfter(endDate);
    }

    /** 到期日是否已经排完（最后一期的下一期已越过结束日期）。 */
    public boolean hasNoFurtherDueDates() {
        return endDate != null && nextDueDate.isAfter(endDate);
    }

    // =====================================================================
    // 展示与派生
    // =====================================================================

    public boolean isActive() {
        return status == RecurringStatus.ACTIVE;
    }

    public boolean isPaused() {
        return status == RecurringStatus.PAUSED;
    }

    public boolean isEnded() {
        return status == RecurringStatus.ENDED;
    }

    /** 只有生效中的规则才生成草稿（BR-809）。 */
    public boolean canGenerate() {
        return status == RecurringStatus.ACTIVE;
    }

    /** 频率描述（"每 3 个月"）。 */
    public String describeFrequency() {
        return frequency.describe(intervalCount);
    }

    /** 周期描述（"2026-01-31 起，每月"）。 */
    public String describeSchedule() {
        return endDate == null
                ? String.format("%s 起，%s", startDate, describeFrequency())
                : String.format("%s ~ %s，%s", startDate, endDate, describeFrequency());
    }

    public RecurringRule withName(String newName, String newRemark) {
        return new RecurringRule(id, newName, txnType, amount, accountId, categoryId, memberId,
                frequency, intervalCount, startDate, endDate, nextDueDate, status, newRemark,
                createdAt, updatedAt);
    }

    public RecurringRule withTemplate(Money newAmount, long newAccountId, Long newCategoryId,
                                      Long newMemberId, String newRemark) {
        return new RecurringRule(id, name, txnType, newAmount, newAccountId, newCategoryId,
                newMemberId, frequency, intervalCount, startDate, endDate, nextDueDate, status,
                newRemark, createdAt, updatedAt);
    }

    public RecurringRule withSchedule(RecurrenceFrequency newFrequency, int newInterval,
                                      LocalDate newStartDate, LocalDate newEndDate,
                                      LocalDate newNextDueDate) {
        return new RecurringRule(id, name, txnType, amount, accountId, categoryId, memberId,
                newFrequency, newInterval, newStartDate, newEndDate, newNextDueDate, status, remark,
                createdAt, updatedAt);
    }

    public RecurringRule withNextDueDate(LocalDate newNextDueDate) {
        return new RecurringRule(id, name, txnType, amount, accountId, categoryId, memberId,
                frequency, intervalCount, startDate, endDate, newNextDueDate, status, remark,
                createdAt, updatedAt);
    }

    public RecurringRule withStatus(RecurringStatus newStatus) {
        return new RecurringRule(id, name, txnType, amount, accountId, categoryId, memberId,
                frequency, intervalCount, startDate, endDate, nextDueDate, newStatus, remark,
                createdAt, updatedAt);
    }
}
