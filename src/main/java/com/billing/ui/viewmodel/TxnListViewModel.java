package com.billing.ui.viewmodel;

import com.billing.domain.Category;
import com.billing.domain.PageResult;
import com.billing.domain.TxnQuery;
import com.billing.domain.TxnType;
import com.billing.domain.TxnView;
import com.billing.infra.Formatters;
import com.billing.repository.TxnRepository;
import com.billing.service.AccountService;
import com.billing.service.CategoryService;
import com.billing.service.MemberService;
import com.billing.service.TransactionService;
import com.billing.service.FamilyFinanceService;
import com.billing.security.SecuritySession;
import com.billing.domain.DateRange;
import com.billing.domain.PeriodTotals;
import com.billing.service.validation.ValidationResult;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

/**
 * 账单列表页视图模型（P-04）。
 *
 * <h2>页脚为什么有两组合计</h2>
 * 一组是"当前筛选出来的这些账单加起来是多少"（列表口径，包含余额调整与转账），
 * 另一组是"这个月的收入与支出"（统计口径，排除转账与余额调整，INV-5）。
 * 两者数字不同不是 Bug，而是两种问题；界面必须把口径写在标签上，
 * 否则用户会以为程序算错了——这也正是 {@code sumListedByType} 与 {@code sumStatsByType}
 * 在仓储层被拆成两个方法的原因。
 */
public final class TxnListViewModel {

    /** 列表行：字段已是"可直接显示"的形式。 */
    public record TxnRow(long id, String timeText, String typeLabel, String accountPath,
                         String categoryPath, String remarkText, String amountText,
                         String memberText, String statusLabel, String sourceLabel,
                         boolean voided, boolean income, boolean transfer) {
    }

    /** 排序选项（白名单：由 {@link TxnQuery.SortField} 与方向组合而来，用户无法输入自由文本）。 */
    public record SortOption(TxnQuery.SortField field, boolean descending, String label) {

        @Override
        public String toString() {
            return label;
        }
    }

    /** 状态筛选：默认只看正常账单；"全部"用于找回已作废的（BR-314）。 */
    public enum StatusFilter {
        NORMAL("只看正常"), VOIDED("只看已作废"), ALL("全部（含已作废）");

        private final String label;

        StatusFilter(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private final TransactionService transactionService;
    private final AccountService accountService;
    private final CategoryService categoryService;
    private final MemberService memberService;
    private final FamilyFinanceService familyFinance;
    private final SecuritySession session;

    private final ObservableList<TxnRow> rows = FXCollections.observableArrayList();
    private final ObservableList<SortOption> sortOptions = FXCollections.observableArrayList(
            new SortOption(TxnQuery.SortField.TIME, true, "时间（新→旧）"),
            new SortOption(TxnQuery.SortField.TIME, false, "时间（旧→新）"),
            new SortOption(TxnQuery.SortField.AMOUNT, true, "金额（大→小）"),
            new SortOption(TxnQuery.SortField.AMOUNT, false, "金额（小→大）"),
            new SortOption(TxnQuery.SortField.CREATED_AT, true, "录入时间（新→旧）"),
            new SortOption(TxnQuery.SortField.CREATED_AT, false, "录入时间（旧→新）"));

    private final StringProperty keyword = new SimpleStringProperty("");
    private final ObjectProperty<LocalDate> dateFrom = new SimpleObjectProperty<>(null);
    private final ObjectProperty<LocalDate> dateTo = new SimpleObjectProperty<>(null);
    private final ObjectProperty<TxnType> typeFilter = new SimpleObjectProperty<>(null);
    private final ObjectProperty<StatusFilter> statusFilter = new SimpleObjectProperty<>(StatusFilter.NORMAL);
    private final ObjectProperty<Long> accountId = new SimpleObjectProperty<>(null);
    private final ObjectProperty<Long> categoryId = new SimpleObjectProperty<>(null);
    private final ObjectProperty<Long> memberId = new SimpleObjectProperty<>(null);
    private final ObjectProperty<SortOption> sortOption = new SimpleObjectProperty<>(null);

    private final StringProperty pageText = new SimpleStringProperty("");
    private final StringProperty footerText = new SimpleStringProperty("");
    private final StringProperty statsFooterText = new SimpleStringProperty("");
    private final StringProperty rangeText = new SimpleStringProperty("");
    private final ReadOnlyObjectWrapper<QueryState> state =
            new ReadOnlyObjectWrapper<>(QueryState.IDLE);
    private Instant lastSuccessAt;

    private int page = 1;
    private int pageSize = TxnQuery.DEFAULT_PAGE_SIZE;
    private long totalCount;
    private int totalPages;

    public TxnListViewModel(TransactionService transactionService, AccountService accountService,
                            CategoryService categoryService, MemberService memberService) {
        this.transactionService = transactionService;
        this.accountService = accountService;
        this.categoryService = categoryService;
        this.memberService = memberService;
        this.familyFinance = null;
        this.session = null;
        sortOption.set(sortOptions.get(0));
    }

    public TxnListViewModel(TransactionService transactionService, AccountService accountService,
            CategoryService categoryService, MemberService memberService,
            FamilyFinanceService familyFinance, SecuritySession session) {
        this.transactionService = transactionService;
        this.accountService = accountService;
        this.categoryService = categoryService;
        this.memberService = memberService;
        this.familyFinance = familyFinance;
        this.session = session;
        sortOption.set(sortOptions.get(0));
    }

    // ================= 绑定入口 =================

    public ObservableList<TxnRow> rows() {
        return rows;
    }

    /** 当前查询状态；ERROR/STALE_SNAPSHOT 时不得把旧账单当作最新结果。 */
    public ReadOnlyObjectProperty<QueryState> stateProperty() {
        return state.getReadOnlyProperty();
    }

    public QueryState state() {
        return state.get();
    }

    /** 最后一次成功查询的时间；失败查询不会推进它。 */
    public Instant lastSuccessAt() {
        return lastSuccessAt;
    }

    /** 查询失败时清空当前结果，避免旧账单/旧合计继续显示。 */
    public void clearForError() {
        state.set(QueryState.ERROR);
        clearRowsForInvalidSnapshot();
    }

    /** 身份、权限或账本状态变化后主动作废旧结果。 */
    public void invalidate() {
        state.set(QueryState.STALE_SNAPSHOT);
        clearRowsForInvalidSnapshot();
    }

    private void clearRowsForInvalidSnapshot() {
        rows.clear();
        totalCount = 0;
        totalPages = 0;
        rangeText.set("读取失败，已隐藏上次结果");
        footerText.set("本次查询失败，未显示旧数据。");
        statsFooterText.set("请检查数据库后重试。");
        pageText.set("");
    }

    public ObservableList<SortOption> sortOptions() {
        return sortOptions;
    }

    public StringProperty keywordProperty() {
        return keyword;
    }

    public ObjectProperty<LocalDate> dateFromProperty() {
        return dateFrom;
    }

    public ObjectProperty<LocalDate> dateToProperty() {
        return dateTo;
    }

    public ObjectProperty<TxnType> typeFilterProperty() {
        return typeFilter;
    }

    public ObjectProperty<StatusFilter> statusFilterProperty() {
        return statusFilter;
    }

    public ObjectProperty<Long> accountIdProperty() {
        return accountId;
    }

    public ObjectProperty<Long> categoryIdProperty() {
        return categoryId;
    }

    public ObjectProperty<Long> memberIdProperty() {
        return memberId;
    }

    public ObjectProperty<SortOption> sortOptionProperty() {
        return sortOption;
    }

    public StringProperty pageTextProperty() {
        return pageText;
    }

    public StringProperty footerTextProperty() {
        return footerText;
    }

    public StringProperty statsFooterTextProperty() {
        return statsFooterText;
    }

    public StringProperty rangeTextProperty() {
        return rangeText;
    }

    public long totalCount() {
        return totalCount;
    }

    public int page() {
        return page;
    }

    public int totalPages() {
        return totalPages;
    }

    public void setPageSize(int value) {
        this.pageSize = Math.min(TxnQuery.MAX_PAGE_SIZE, Math.max(1, value));
    }

    // ================= 查询 =================

    /** 由当前筛选条件构造查询对象（排序走白名单枚举）。 */
    public TxnQuery toQuery() {
        TxnQuery.Builder builder = TxnQuery.builder()
                .keyword(keyword.get())
                .dateRange(dateFrom.get(), dateTo.get())
                .accountId(accountId.get())
                .categoryId(categoryId.get())
                .memberId(memberId.get())
                .page(page)
                .pageSize(pageSize);
        if (typeFilter.get() != null) {
            builder.types(EnumSet.of(typeFilter.get()));
        }
        switch (statusFilter.get() == null ? StatusFilter.NORMAL : statusFilter.get()) {
            case NORMAL -> builder.statuses(EnumSet.of(com.billing.domain.TxnStatus.NORMAL));
            case VOIDED -> builder.statuses(EnumSet.of(com.billing.domain.TxnStatus.VOID));
            case ALL -> builder.includeVoided(true);
        }
        SortOption option = sortOption.get() == null ? sortOptions.get(0) : sortOption.get();
        builder.sort(option.field(), option.descending());
        return builder.build();
    }

    /** 按当前条件重新查询。 */
    public void reload() {
        state.set(QueryState.LOADING);
        try {
            queryAndApply();
            // 页码夹取：作废/撤销等操作会让总页数缩水，
            // 停在"第 3 页"而总页数变成 2 时会看到一张空表和"第 3 / 2 页"的字样。
            // 夹回最后一页并重查一次；没有任何数据时回到第 1 页。
            if (totalPages == 0) {
                page = 1;
            } else if (page > totalPages) {
                page = totalPages;
                queryAndApply();
            }
            lastSuccessAt = Instant.now();
            state.set(rows.isEmpty() ? QueryState.EMPTY : QueryState.SUCCESS);
        } catch (RuntimeException e) {
            clearForError();
            throw e;
        }
    }

    private void queryAndApply() {
        PageResult<TxnView> result = familyFinance == null ? transactionService.search(toQuery())
                : familyFinance.transactions(session.requireCurrent(), toQuery());
        rows.setAll(result.items().stream().map(this::toRow).toList());
        totalCount = result.totalCount();
        totalPages = result.totalPages();
        rangeText.set(result.rangeDescription());
        pageText.set(totalPages == 0 ? "第 1 页" : String.format("第 %d / %d 页", page, totalPages));
        refreshFooters();
    }

    /** 改变筛选或排序后回到第一页（否则会停在"第 5 页"却只剩 2 页数据）。 */
    public void reloadFromFirstPage() {
        page = 1;
        reload();
    }

    public void nextPage() {
        if (page < totalPages) {
            page++;
            reload();
        }
    }

    public void previousPage() {
        if (page > 1) {
            page--;
            reload();
        }
    }

    /** 重置全部筛选条件。 */
    public void clearFilters() {
        keyword.set("");
        dateFrom.set(null);
        dateTo.set(null);
        typeFilter.set(null);
        statusFilter.set(StatusFilter.NORMAL);
        accountId.set(null);
        categoryId.set(null);
        memberId.set(null);
        sortOption.set(sortOptions.get(0));
        page = 1;
        reload();
    }

    private void refreshFooters() {
        TxnQuery query = toQuery();
        if (familyFinance != null) {
            List<TxnView> listed = familyFinance.transactions(session.requireCurrent(), query.toBuilder()
                    .page(1).pageSize(TxnRepository.MAX_EXPORT_ROWS).build()).items();
            footerText.set(String.format("当前筛选合计：收入 %s · 支出 %s · 转账 %s",
                    amountOfViews(listed, TxnType.INCOME), amountOfViews(listed, TxnType.EXPENSE),
                    amountOfViews(listed, TxnType.TRANSFER)));
            LocalDate month = dateFrom.get() == null ? LocalDate.now() : dateFrom.get();
            PeriodTotals totals = familyFinance.totals(session.requireCurrent(), DateRange.ofMonth(month));
            statsFooterText.set(String.format("%s 统计口径：收入 %s · 支出 %s（不含转账与余额调整）",
                    Formatters.monthKey(month), totals.income().format(), totals.expense().format()));
            return;
        }
        List<TxnRepository.AmountByType> listed = transactionService.listedTotals(query);
        footerText.set(String.format("本页筛选合计：收入 %s · 支出 %s · 转账 %s",
                amountOf(listed, TxnType.INCOME), amountOf(listed, TxnType.EXPENSE),
                amountOf(listed, TxnType.TRANSFER)));

        // 统计口径按"筛选范围的起始月"或"本月"计算，并明确标注口径差异
        LocalDate month = dateFrom.get() == null ? LocalDate.now() : dateFrom.get();
        List<TxnRepository.AmountByType> stats = transactionService.statsTotalsForMonth(month);
        statsFooterText.set(String.format("%s 统计口径：收入 %s · 支出 %s（不含转账与余额调整）",
                Formatters.monthKey(month), amountOf(stats, TxnType.INCOME),
                amountOf(stats, TxnType.EXPENSE)));
    }

    private String amountOf(List<TxnRepository.AmountByType> totals, TxnType type) {
        return totals.stream().filter(row -> row.type() == type)
                .map(row -> row.total().format()).findFirst().orElse("¥0.00");
    }

    private String amountOfViews(List<TxnView> views, TxnType type) {
        long total = views.stream().filter(view -> view.txn().txnType() == type)
                .mapToLong(view -> view.txn().amountMinor().toMinor()).sum();
        return com.billing.domain.Money.ofMinor(total).format();
    }

    // ================= 单笔动作 =================

    /** 作废一笔；返回提示文案。 */
    public String voidOne(long txnId, String reason) {
        TxnView view = familyFinance == null ? transactionService.detail(txnId)
                : familyFinance.transaction(session.requireCurrent(), txnId);
        if (familyFinance == null) transactionService.voidTxn(null, txnId, reason);
        else familyFinance.voidTransaction(session.requireCurrent(), txnId, reason);
        reload();
        return String.format("已作废这笔 %s 的「%s」账单，余额已回退",
                view.txn().amountMinor().format(),
                view.categoryPath().isEmpty() ? view.accountPath() : view.categoryPath());
    }

    /** 撤销作废；返回提示文案。 */
    public String unvoidOne(long txnId) {
        if (familyFinance == null) transactionService.unvoid(null, txnId);
        else familyFinance.unvoidTransaction(session.requireCurrent(), txnId);
        reload();
        return "已撤销作废，这笔账单重新计入余额与统计";
    }

    /** 批量作废（P-07）：由 Service 负责事前快照与单事务（G-31）。 */
    public String voidSelected(List<Long> txnIds, String reason) {
        TransactionService.BatchVoidResult result = familyFinance == null
                ? transactionService.voidBatch(null, txnIds, reason)
                : familyFinance.voidTransactions(session.requireCurrent(), txnIds, reason);
        reload();
        return result.describe();
    }

    /**
     * 影响面预览：选中这些账单会作废多少笔、合计多少钱（确认框里显示，G-31）。
     *
     * <p>逐笔按 id 直接读取，而不是"查第一页再看选中项在不在这页里"——后者在选中项跨越分页时
     * 会少报影响面（实测踩过：选 2 笔只报 1 笔），而"批量操作的影响面少报"正是最危险的那类错误。
     */
    public String describeSelection(List<Long> txnIds) {
        long total = 0;
        int count = 0;
        for (Long id : txnIds) {
            TxnView view = familyFinance == null ? transactionService.detail(id)
                    : familyFinance.transaction(session.requireCurrent(), id);
            total += view.txn().amountMinor().toMinor();
            count++;
        }
        return String.format("已选择 %d 笔账单，金额合计 %s", count,
                com.billing.domain.Money.ofMinor(total).format());
    }

    /** 校验筛选条件（日期顺序、金额区间由 TxnQuery 构造时校验，这里给出界面可用的错误）。 */
    public ValidationResult validateFilters() {
        ValidationResult result = new ValidationResult();
        if (dateFrom.get() != null && dateTo.get() != null && dateFrom.get().isAfter(dateTo.get())) {
            result.reject("dateRange", "开始日期不能晚于结束日期");
        }
        return result;
    }

    /** 可选的账户/分类/成员（供筛选下拉使用）。 */
    public List<com.billing.domain.Account> filterAccounts() {
        return familyFinance == null ? accountService.list()
                : familyFinance.accounts(session.requireCurrent(), false);
    }

    public List<Category> filterCategories() {
        List<Category> all = new ArrayList<>();
        all.addAll(categoryService.listByType(com.billing.domain.CategoryType.EXPENSE));
        all.addAll(categoryService.listByType(com.billing.domain.CategoryType.INCOME));
        return all;
    }

    public List<com.billing.domain.Member> filterMembers() {
        return familyFinance == null ? memberService.list()
                : List.of(memberService.require(session.requireCurrent().memberId()));
    }

    /** 供导出的取数（阶段 12 的导出复用同一批筛选条件）。 */
    public List<TxnView> fetchAllForExport() {
        TxnQuery query = toQuery().toBuilder().page(1)
                .pageSize(TxnRepository.MAX_EXPORT_ROWS).build();
        return familyFinance == null ? transactionService.search(query).items()
                : familyFinance.transactions(session.requireCurrent(), query).items();
    }

    private TxnRow toRow(TxnView view) {
        long signed = view.txn().signedAmountMinorFor(view.txn().accountId());
        String amountText = switch (view.txn().txnType()) {
            case INCOME -> "+" + view.txn().amountMinor().format();
            case EXPENSE -> "-" + view.txn().amountMinor().format();
            case TRANSFER -> (signed < 0 ? "-" : "+") + view.txn().amountMinor().format();
        };
        return new TxnRow(view.txn().id(),
                Formatters.toDisplay(view.txn().txnTime()),
                view.txn().txnType().label(),
                view.accountPath(),
                view.categoryPath(),
                view.txn().remark() == null ? "" : view.txn().remark(),
                amountText,
                view.memberNameOrUnspecified(),
                view.txn().status().label(),
                view.txn().source().label(),
                view.txn().isVoid(),
                view.txn().txnType() == TxnType.INCOME,
                view.txn().isTransfer());
    }

    /** 供测试断言：当前生效的排序是否来自白名单。 */
    public Set<TxnQuery.SortField> allowedSortFields() {
        return EnumSet.allOf(TxnQuery.SortField.class);
    }
}
