package com.billing.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.Set;

/**
 * 账单查询条件（BR: 账单查询 / BR-xxx 排序白名单）。
 *
 * <p><b>排序字段为什么做成枚举</b>：查询条件最终会变成 SQL 的 {@code ORDER BY} 片段，而 SQL 片段
 * 无法用参数绑定。把可选值限制为枚举，仓储层就能用 {@code switch} 映射到固定字符串
 * （见 docs/DESIGN.md §13.7 第 2 条）；用户输入永远不可能进入 SQL 文本。
 *
 * <p>筛选条件之间是"与"关系；{@code null} / 空集合表示该条件不参与筛选（而不是"匹配空值"）。
 */
public final class TxnQuery {

    /** 排序字段白名单。新增字段时必须同时更新仓储层的映射，并由测试覆盖。 */
    public enum SortField {
        /** 账单时间（默认）。 */
        TIME("账单时间"),
        /** 金额。 */
        AMOUNT("金额"),
        /** 创建时间（录入顺序）。 */
        CREATED_AT("录入时间");

        private final String label;

        SortField(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** 默认每页条数（设置项 txn.list.page.size 的默认值）。 */
    public static final int DEFAULT_PAGE_SIZE = 50;

    /** 每页条数上限，防止一次拉取过多数据把界面拖死。 */
    public static final int MAX_PAGE_SIZE = 500;

    private final String keyword;
    private final LocalDate dateFrom;
    private final LocalDate dateTo;
    private final Set<TxnType> txnTypes;
    private final Set<TxnStatus> statuses;
    private final Long accountId;
    private final Long categoryId;
    private final Long memberId;
    private final Money amountFrom;
    private final Money amountTo;
    private final SortField sortField;
    private final boolean descending;
    private final int page;
    private final int pageSize;

    private TxnQuery(Builder builder) {
        this.keyword = builder.keyword;
        this.dateFrom = builder.dateFrom;
        this.dateTo = builder.dateTo;
        this.txnTypes = builder.txnTypes.isEmpty() ? Set.of() : EnumSet.copyOf(builder.txnTypes);
        this.statuses = builder.statuses.isEmpty() ? Set.of() : EnumSet.copyOf(builder.statuses);
        this.accountId = builder.accountId;
        this.categoryId = builder.categoryId;
        this.memberId = builder.memberId;
        this.amountFrom = builder.amountFrom;
        this.amountTo = builder.amountTo;
        this.sortField = builder.sortField;
        this.descending = builder.descending;
        this.page = Math.max(1, builder.page);
        this.pageSize = Math.min(MAX_PAGE_SIZE, Math.max(1, builder.pageSize));
        if (dateFrom != null && dateTo != null && dateFrom.isAfter(dateTo)) {
            throw new DomainException("开始日期不能晚于结束日期");
        }
        if (amountFrom != null && amountTo != null && amountFrom.compareTo(amountTo) > 0) {
            throw new DomainException("金额下限不能大于上限");
        }
    }

    /** 默认查询：全部正常账单，按时间倒序，第一页。 */
    public static TxnQuery all() {
        return builder().build();
    }

    /** 只看已作废的账单（"找回"入口，BR-314）。 */
    public static TxnQuery voidedOnly() {
        return builder().statuses(EnumSet.of(TxnStatus.VOID)).build();
    }

    /** 某个月份的正常账单（月报与总览使用；左闭右开，避免月末重复计入）。 */
    public static TxnQuery forMonth(LocalDate anyDayInMonth) {
        LocalDate firstDay = anyDayInMonth.withDayOfMonth(1);
        return builder()
                .dateRange(firstDay, firstDay.plusMonths(1).minusDays(1))
                .build();
    }

    /** 某个账户的流水。 */
    public static TxnQuery forAccount(long accountId) {
        return builder().accountId(accountId).build();
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * 基于当前条件开一个新的构造器（已复制的字段可继续覆盖）。
     *
     * <p>用途：导出需要"保持筛选条件不变、只翻页"，界面也需要在保留条件的前提下换排序。
     * 若没有这个方法，调用方就得把十几个字段重新写一遍——漏掉一个筛选条件就会得到
     * 口径不同的结果，而这种错误很难被肉眼发现。
     */
    public Builder toBuilder() {
        return new Builder()
                .keyword(keyword)
                .dateRange(dateFrom, dateTo)
                .types(txnTypes.isEmpty() ? EnumSet.noneOf(TxnType.class) : EnumSet.copyOf(txnTypes))
                .statuses(statuses.isEmpty() ? EnumSet.noneOf(TxnStatus.class) : EnumSet.copyOf(statuses))
                .accountId(accountId)
                .categoryId(categoryId)
                .memberId(memberId)
                .amountRange(amountFrom, amountTo)
                .sort(sortField, descending)
                .page(page)
                .pageSize(pageSize);
    }

    // ---- 访问器：仅暴露读取，修改一律通过 Builder（条件对象不可变） ----

    public String keyword() {
        return keyword;
    }

    public LocalDate dateFrom() {
        return dateFrom;
    }

    public LocalDate dateTo() {
        return dateTo;
    }

    public Set<TxnType> txnTypes() {
        return txnTypes;
    }

    public Set<TxnStatus> statuses() {
        return statuses;
    }

    public Long accountId() {
        return accountId;
    }

    public Long categoryId() {
        return categoryId;
    }

    public Long memberId() {
        return memberId;
    }

    public Money amountFrom() {
        return amountFrom;
    }

    public Money amountTo() {
        return amountTo;
    }

    public SortField sortField() {
        return sortField;
    }

    public boolean descending() {
        return descending;
    }

    public int page() {
        return page;
    }

    public int pageSize() {
        return pageSize;
    }

    /** 偏移量（SQL LIMIT/OFFSET 使用）。 */
    public int offset() {
        // 用 long 先算再夹回 int：page 可以被分页控件或脚本设得很大，
        // (page - 1) * pageSize 在 int 下会溢出成负数，那会让 LIMIT/OFFSET 取到荒唐的值。
        // 这里不抛异常而是夹到上限：翻页翻过头应当表现为"没有更多数据"，而不是报错。
        long offset = (long) (page - 1) * pageSize;
        return offset > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) offset;
    }

    /**
     * 时间范围下界（<b>左闭</b>）：当日起点；无下界时返回 null。
     *
     * <p>刻意返回 {@code LocalDateTime} 而不是数据库文本：格式转换属于仓储层的职责，
     * 领域对象保持"无依赖"（见 docs/DESIGN.md §14）。
     */
    public LocalDateTime startTimeInclusive() {
        return dateFrom == null ? null : dateFrom.atStartOfDay();
    }

    /**
     * 时间范围上界（<b>右开</b>）：结束日的次日零点；无上界时返回 null。
     *
     * <p>右开区间让"6 月 1 日到 6 月 30 日"不会漏掉 6 月 30 日 23:59 的账单，
     * 也不会在跨月统计时重复计入（T-Repo-07）。
     */
    public LocalDateTime endTimeExclusive() {
        return dateTo == null ? null : dateTo.plusDays(1).atStartOfDay();
    }

    /** 是否需要按关键字筛选（仓储层据此决定要不要拼 LIKE 子句）。 */
    public boolean hasKeyword() {
        return keyword != null && !keyword.isBlank();
    }

    /** 供日志与审计使用的简短描述（不含用户隐私明细，只给条件数量）。 */
    public String describe() {
        return String.format("TxnQuery[时间=%s..%s, 类型=%s, 状态=%s, 账户=%s, 分类=%s, 成员=%s, "
                        + "金额=%s..%s, 关键字=%s, 排序=%s%s, 第%d页/%d条]",
                dateFrom, dateTo, txnTypes, statuses, accountId, categoryId, memberId,
                amountFrom, amountTo, hasKeyword() ? "有" : "无",
                sortField, descending ? " 降序" : " 升序", page, pageSize);
    }

    /** 条件构造器（可变，构建后不可变）。 */
    public static final class Builder {

        private String keyword;
        private LocalDate dateFrom;
        private LocalDate dateTo;
        private Set<TxnType> txnTypes = EnumSet.noneOf(TxnType.class);
        private Set<TxnStatus> statuses = EnumSet.of(TxnStatus.NORMAL);
        private Long accountId;
        private Long categoryId;
        private Long memberId;
        private Money amountFrom;
        private Money amountTo;
        private SortField sortField = SortField.TIME;
        private boolean descending = true;
        private int page = 1;
        private int pageSize = DEFAULT_PAGE_SIZE;

        public Builder keyword(String value) {
            this.keyword = value == null || value.isBlank() ? null : value.strip();
            return this;
        }

        public Builder dateRange(LocalDate from, LocalDate to) {
            this.dateFrom = from;
            this.dateTo = to;
            return this;
        }

        public Builder dateFrom(LocalDate from) {
            this.dateFrom = from;
            return this;
        }

        public Builder dateTo(LocalDate to) {
            this.dateTo = to;
            return this;
        }

        public Builder types(Set<TxnType> value) {
            this.txnTypes = value;
            return this;
        }

        public Builder statuses(Set<TxnStatus> value) {
            this.statuses = value;
            return this;
        }

        public Builder includeVoided(boolean include) {
            this.statuses = include ? EnumSet.allOf(TxnStatus.class) : EnumSet.of(TxnStatus.NORMAL);
            return this;
        }

        public Builder accountId(Long value) {
            this.accountId = value;
            return this;
        }

        public Builder categoryId(Long value) {
            this.categoryId = value;
            return this;
        }

        public Builder memberId(Long value) {
            this.memberId = value;
            return this;
        }

        public Builder amountRange(Money from, Money to) {
            this.amountFrom = from;
            this.amountTo = to;
            return this;
        }

        public Builder sort(SortField field, boolean desc) {
            this.sortField = field;
            this.descending = desc;
            return this;
        }

        public Builder page(int value) {
            this.page = value;
            return this;
        }

        public Builder pageSize(int value) {
            this.pageSize = value;
            return this;
        }

        public TxnQuery build() {
            return new TxnQuery(this);
        }
    }

    /** 便于测试与日志：是否只查已作废账单。 */
    public boolean includesOnlyVoided() {
        return statuses.size() == 1 && statuses.contains(TxnStatus.VOID);
    }

    /** 排序方向的 SQL 关键字（仓储层直接用，不由用户输入决定）。 */
    public String orderDirection() {
        return descending ? "DESC" : "ASC";
    }
}
