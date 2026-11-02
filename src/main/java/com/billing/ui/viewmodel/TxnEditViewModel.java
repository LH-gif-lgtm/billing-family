package com.billing.ui.viewmodel;

import com.billing.domain.Account;
import com.billing.domain.Category;
import com.billing.domain.CategoryType;
import com.billing.domain.Member;
import com.billing.domain.Money;
import com.billing.domain.Txn;
import com.billing.domain.TxnType;
import com.billing.infra.Formatters;
import com.billing.infra.ValidationException;
import com.billing.service.AccountService;
import com.billing.service.CategoryService;
import com.billing.service.MemberService;
import com.billing.service.SaveOutcome;
import com.billing.service.TransactionCommand;
import com.billing.service.TransactionService;
import com.billing.service.FamilyFinanceService;
import com.billing.security.SecuritySession;
import com.billing.domain.DataVisibility;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

/**
 * 「记一笔」/「修改账单」共用的视图模型（P-03 / P-06）。
 *
 * <h2>三个关键设计</h2>
 * <ol>
 *   <li><b>新建与修改共用一个表单</b>：两者字段完全相同，分开写两份表单必然导致"改了一处忘了另一处"。
 *       编辑模式下额外加载原账单，并把按钮文案换成"保存修改"。</li>
 *   <li><b>提交令牌（submitToken）在表单打开时生成一次，重试时沿用</b>：
 *       这正是 G-07 防重复提交的关键——用户点两次"保存"、或者因为"疑似重复"确认后再次提交，
 *       令牌不变，因此第二笔不会被创建（Service 会返回"已保存"）。</li>
 *   <li><b>{@code save()} 返回 {@link SaveOutcome} 而不是布尔值</b>：界面据此区分
 *       "已保存"、"已保存过（重复提交）"、"需要确认（附警示）"三种结果，
 *       而不是把后两种都当成失败（G-09/G-11/G-12/G-17）。</li>
 * </ol>
 */
public final class TxnEditViewModel {

    /**
     * 表单的默认时间：**取"此刻"而不是类加载那一刻**。
     *
     * <p>原来写成 {@code static final LocalTime.now()}——它在类第一次被加载时就固定了，
     * 于是程序开着不动一整天之后，新建表单的时间仍然是早上启动时的那个时刻（时间预览会一直停在那里）。
     * 改成每次取用时现算。
     */
    private static LocalTime defaultTime() {
        return LocalTime.now().withSecond(0).withNano(0);
    }

    /** 「最近使用」的取样范围与展示数量（V2）。 */
    private static final int RECENT_SCAN_SIZE = 50;
    private static final int RECENT_CATEGORY_COUNT = 6;
    private static final int RECENT_ACCOUNT_COUNT = 3;

    private final TransactionService transactionService;
    private final AccountService accountService;
    private final CategoryService categoryService;
    private final MemberService memberService;
    private final FamilyFinanceService familyFinance;
    private final SecuritySession session;

    private final ObjectProperty<TxnType> type =
            new SimpleObjectProperty<>(TxnType.EXPENSE);
    private final ObjectProperty<Money> amount = new SimpleObjectProperty<>(null);
    private final ObjectProperty<Account> account = new SimpleObjectProperty<>(null);
    private final ObjectProperty<Account> targetAccount = new SimpleObjectProperty<>(null);
    private final ObjectProperty<Category> category = new SimpleObjectProperty<>(null);
    private final ObjectProperty<Member> member = new SimpleObjectProperty<>(null);
    private final ObjectProperty<LocalDate> date = new SimpleObjectProperty<>(LocalDate.now());
    private final StringProperty timeText = new SimpleStringProperty(
            defaultTime().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")));
    private final StringProperty remark = new SimpleStringProperty("");

    private final ObservableList<Account> accounts = FXCollections.observableArrayList();
    private final ObservableList<Category> categories = FXCollections.observableArrayList();
    private final ObservableList<Member> members = FXCollections.observableArrayList();

    /** V2：最近使用的分类 / 账户（按使用次数排序，供表单上的快捷项使用）。 */
    private final ObservableList<Category> recentCategories = FXCollections.observableArrayList();
    private final ObservableList<Account> recentAccounts = FXCollections.observableArrayList();

    private final ReadOnlyBooleanWrapper editing = new ReadOnlyBooleanWrapper(false);
    private final ReadOnlyBooleanWrapper transfer = new ReadOnlyBooleanWrapper(false);

    /** 表单会话内固定的幂等令牌（G-07）。 */
    private String submitToken = UUID.randomUUID().toString();

    /**
     * 表单刚打开时的状态快照（用于判断"有没有未保存的修改"，G-42）。
     *
     * <p>用命令对象的相等性比较，而不是逐个字段比对：{@code TransactionCommand} 是 record，
     * 值相等语义由编译器保证；逐字段写一遍"改过没有"迟早会漏掉某个字段。
     */
    private TransactionCommand baseline;
    private Long editingTxnId;

    public TxnEditViewModel(TransactionService transactionService, AccountService accountService,
                            CategoryService categoryService, MemberService memberService) {
        this.transactionService = transactionService;
        this.accountService = accountService;
        this.categoryService = categoryService;
        this.memberService = memberService;
        this.familyFinance = null;
        this.session = null;

        installTypeListener();
    }

    public TxnEditViewModel(TransactionService transactionService, AccountService accountService,
            CategoryService categoryService, MemberService memberService,
            FamilyFinanceService familyFinance, SecuritySession session) {
        this.transactionService = transactionService;
        this.accountService = accountService;
        this.categoryService = categoryService;
        this.memberService = memberService;
        this.familyFinance = familyFinance;
        this.session = session;

        installTypeListener();
    }

    private void installTypeListener() {
        type.addListener((observable, old, now) -> {
            transfer.set(now == TxnType.TRANSFER);
            if (now == TxnType.TRANSFER) {
                // 转账没有分类（BR-205）：清空并禁用分类选择，而不是让用户选了再被拒
                category.set(null);
            } else if (category.get() != null
                    && !category.get().type().matches(now)) {
                // 收支互换时清掉类型不匹配的分类，避免提交时才报错
                category.set(null);
            }
            reloadCategories();
            // 快捷分类只应在当前类型的可选分类里挑。只在切页时刷新会让"收入"模式仍显示
            // 支出快捷项（如买菜），点一下就会得到一个与类型不匹配的分类。
            reloadRecentPicks();
        });
    }

    // ================= 表单状态 =================

    public ObjectProperty<TxnType> typeProperty() {
        return type;
    }

    public ObjectProperty<Money> amountProperty() {
        return amount;
    }

    public ObjectProperty<Account> accountProperty() {
        return account;
    }

    public ObjectProperty<Account> targetAccountProperty() {
        return targetAccount;
    }

    public ObjectProperty<Category> categoryProperty() {
        return category;
    }

    public ObjectProperty<Member> memberProperty() {
        return member;
    }

    public ObjectProperty<LocalDate> dateProperty() {
        return date;
    }

    public StringProperty timeTextProperty() {
        return timeText;
    }

    public StringProperty remarkProperty() {
        return remark;
    }

    public ObservableList<Account> accounts() {
        return accounts;
    }

    public ObservableList<Category> categories() {
        return categories;
    }

    public ObservableList<Member> members() {
        return members;
    }

    /** 是否处于修改模式。 */
    public ReadOnlyBooleanProperty editingProperty() {
        return editing.getReadOnlyProperty();
    }

    /** 当前是否转账（界面据此显示/隐藏分类与转入账户）。 */
    public ReadOnlyBooleanProperty transferProperty() {
        return transfer.getReadOnlyProperty();
    }

    public String titleText() {
        return editing.get() ? "修改账单" : "记一笔";
    }

    /** 提交按钮文案：修改模式用"保存修改"，新建用"保存"。 */
    public String submitText() {
        return editing.get() ? "保存修改" : "保存";
    }

    /** 最近使用的分类（按使用次数降序，最多 {@value #RECENT_CATEGORY_COUNT} 条）。 */
    public ObservableList<Category> recentCategories() {
        return recentCategories;
    }

    /** 最近使用的账户（按使用次数降序，最多 {@value #RECENT_ACCOUNT_COUNT} 条）。 */
    public ObservableList<Account> recentAccounts() {
        return recentAccounts;
    }

    // ================= 载入 =================

    /** 开始一次新记账（清空表单并生成新的提交令牌）。 */
    public void startCreate() {
        editing.set(false);
        editingTxnId = null;
        submitToken = UUID.randomUUID().toString();
        type.set(TxnType.EXPENSE);
        amount.set(null);
        targetAccount.set(null);
        category.set(null);
        remark.set("");
        date.set(LocalDate.now());
        timeText.set(defaultTime().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")));
        reloadPickers();
        pickDefaults();
        baseline = toCommand();
    }

    /** 载入一笔账单用于修改。 */
    public void loadForEdit(long txnId) {
        Txn txn = familyFinance == null ? transactionService.require(txnId)
                : familyFinance.transaction(session.requireCurrent(), txnId).txn();
        editing.set(true);
        editingTxnId = txnId;
        submitToken = txn.submitToken() == null ? UUID.randomUUID().toString() : txn.submitToken();
        type.set(txn.txnType());
        amount.set(txn.amountMinor());
        remark.set(txn.remark() == null ? "" : txn.remark());
        date.set(txn.txnTime().toLocalDate());
        timeText.set(txn.txnTime().toLocalTime().format(
                java.time.format.DateTimeFormatter.ofPattern("HH:mm")));
        reloadPickers();
        List<Account> visibleAccounts = familyFinance == null ? accountService.list()
                : familyFinance.accounts(session.requireCurrent(), false);
        visibleAccounts.stream().filter(a -> a.id().equals(txn.accountId()))
                .findFirst().ifPresent(account::set);
        if (txn.targetAccountId() != null) {
            visibleAccounts.stream().filter(a -> a.id().equals(txn.targetAccountId()))
                    .findFirst().ifPresent(targetAccount::set);
        } else {
            targetAccount.set(null);
        }
        if (txn.categoryId() != null) {
            categoryService.listAll().stream().filter(c -> c.id().equals(txn.categoryId()))
                    .findFirst().ifPresent(category::set);
        } else {
            category.set(null);
        }
        if (txn.memberId() != null) {
            (familyFinance == null ? memberService.list()
                    : List.of(memberService.require(session.requireCurrent().memberId())))
                    .stream().filter(m -> m.id().equals(txn.memberId()))
                    .findFirst().ifPresent(member::set);
        }
        // 载入完成后再记快照：此前每个 set 都会被算成"用户改了东西"
        baseline = toCommand();
    }

    /** 重新载入下拉数据（账户/分类/成员可能在别的页面被改过）。 */
    public void reloadPickers() {
        accounts.setAll(familyFinance == null ? accountService.listActive()
                : familyFinance.accounts(session.requireCurrent(), true));
        members.setAll(familyFinance == null ? memberService.listActive()
                : List.of(memberService.require(session.requireCurrent().memberId())));
        reloadCategories();
        reloadRecentPicks();
    }

    /**
     * 「最近使用」的分类与账户（V2 新增，属于任务书 §67 允许的新增功能）。
     *
     * <h2>取数与口径</h2>
     * 读最近 {@value #RECENT_SCAN_SIZE} 笔账单（走既有的 {@code TransactionService.search}，
     * <b>没有新增任何查询、没有动 Service 与 Repository</b>），按出现次数排序取前几名。
     * 转账没有分类，因此它们天然不会进入分类榜；账户则取转出账户。
     *
     * <h2>为什么按"出现次数"而不是"最近一次"</h2>
     * 家庭记账里一个月才出现一次的「物业费」不该挤掉天天出现的「买菜」。
     * 次数是最朴素的"你常用它"的证据，而用户对这个词的理解和它一致。
     *
     * <h2>失败时的行为</h2>
     * 读不出来就不显示快捷项——这是纯粹的便利功能，绝不能因为它读失败而拦住记账。
     */
    private void reloadRecentPicks() {
        recentCategories.clear();
        recentAccounts.clear();
        try {
            var query = com.billing.domain.TxnQuery.builder()
                    .page(1).pageSize(RECENT_SCAN_SIZE).build();
            List<com.billing.domain.TxnView> recent = familyFinance == null
                    ? transactionService.search(query).items()
                    : familyFinance.transactions(session.requireCurrent(), query).items();

            Map<Long, Integer> categoryHits = new LinkedHashMap<>();
            Map<Long, Integer> accountHits = new LinkedHashMap<>();
            for (com.billing.domain.TxnView view : recent) {
                if (view.txn().categoryId() != null) {
                    categoryHits.merge(view.txn().categoryId(), 1, Integer::sum);
                }
                accountHits.merge(view.txn().accountId(), 1, Integer::sum);
            }

            // 只在"当前可选"的列表里挑：已停用的分类/账户不该出现在快捷项里
            recentCategories.setAll(topN(categories, Category::id, categoryHits, RECENT_CATEGORY_COUNT));
            recentAccounts.setAll(topN(accounts, Account::id, accountHits, RECENT_ACCOUNT_COUNT));
        } catch (RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger(TxnEditViewModel.class)
                    .debug("读取最近使用的分类/账户失败（不显示快捷项即可）：{}", e.toString());
        }
    }

    /** 按出现次数取前 {@code limit} 个，且必须存在于 {@code available} 里（停用的自动被排除）。 */
    private static <T> List<T> topN(List<T> available, Function<T, Long> idOf,
                                    Map<Long, Integer> hits, int limit) {
        return available.stream()
                .filter(item -> hits.containsKey(idOf.apply(item)))
                .sorted(Comparator.comparingInt((T item) -> hits.getOrDefault(idOf.apply(item), 0))
                        .reversed())
                .limit(limit)
                .toList();
    }

    private void reloadCategories() {
        CategoryType side = type.get() == TxnType.INCOME ? CategoryType.INCOME : CategoryType.EXPENSE;
        categories.setAll(categoryService.listSelectable(side));
    }

    /** 新表单的默认值：账户沿用上次、成员用默认成员（减少点击，§41）。 */
    private void pickDefaults() {
        if (account.get() == null || accounts.stream().noneMatch(a -> a.id().equals(account.get().id()))) {
            accounts.stream().findFirst().ifPresent(account::set);
        }
        memberService.defaultMember().filter(Member::isSelectable).ifPresent(member::set);
    }

    // ================= 提交 =================

    /** 组装当前表单对应的命令（供保存与校验共用）。 */
    /**
     * 表单里有没有未保存的修改（G-42）。
     *
     * <p>与打开时的快照比较：改回原样也算"没有修改"——这比"碰过任何字段就算脏"更贴近用户直觉
     * （手滑改了一下又改回来，不该被拦下问"要放弃修改吗"）。
     */
    public boolean hasUnsavedChanges() {
        if (baseline == null) {
            return false;
        }
        return !toCommand().equals(baseline);
    }

    /** 保存成功后把快照更新到当前状态（此后不再算"有未保存修改"）。 */
    private void markSaved() {
        baseline = toCommand();
    }

    public TransactionCommand toCommand() {
        return new TransactionCommand(type.get(), amount.get(),
                account.get() == null ? 0L : account.get().id(),
                transfer.get() ? (targetAccount.get() == null ? null : targetAccount.get().id()) : null,
                transfer.get() ? null : (category.get() == null ? null : category.get().id()),
                member.get() == null ? null : member.get().id(),
                txnDateTime(), blankToNull(remark.get()), submitToken, false);
    }

    /**
     * 组装记账时间。
     *
     * <p><b>不再兜底成"今天/当前时间"</b>：日期或时间非法时直接报错。
     * 兜底看起来"更友好"，实际是把用户填错的日子悄悄换成另一个日子记进账本——
     * 这是本项目明令禁止的一类行为（G-48）。界面上 {@link #incompleteReason()} 会先拦住，
     * 这里是第二道闸门，防止有人绕过界面直接调用。
     */
    private LocalDateTime txnDateTime() {
        LocalDate day = date.get();
        if (day == null) {
            throw new ValidationException(List.of(new ValidationException.FieldError(
                    "date", "请填写正确的记账日期（例：2026-09-15）")));
        }
        LocalTime parsed = parseTime().orElseThrow(
                () -> new ValidationException(List.of(new ValidationException.FieldError(
                        "time", "请填写正确的时间（例：14:30）"))));
        return LocalDateTime.of(day, parsed.withSecond(0).withNano(0));
    }

    /** 第一次提交：可能返回"需要确认"。 */
    public SaveOutcome save() {
        TransactionCommand command = toCommand();
        SaveOutcome outcome = save(command);
        if (outcome.isSaved()) {
            markSaved();
        }
        return outcome;
    }

    /** 用户确认警示后再次提交（沿用同一个令牌，因此不会产生第二笔）。 */
    public SaveOutcome saveConfirmed() {
        TransactionCommand command = toCommand().confirmedByUser();
        SaveOutcome outcome = save(command);
        if (outcome.isSaved()) {
            markSaved();
        }
        return outcome;
    }

    private SaveOutcome save(TransactionCommand command) {
        if (familyFinance == null) {
            return editing.get() ? transactionService.update(null, editingTxnId, command)
                    : transactionService.create(null, command);
        }
        return editing.get()
                ? familyFinance.updateTransaction(session.requireCurrent(), editingTxnId, command)
                : familyFinance.createTransaction(session.requireCurrent(), command, DataVisibility.PRIVATE);
    }

    /** 保存成功后的提示文案。 */
    public String successMessage(SaveOutcome outcome) {
        if (outcome.alreadySaved()) {
            return "这笔账单已经保存过了（重复提交已拦截）";
        }
        if (editing.get()) {
            return String.format("已保存修改：%s", describeCurrent());
        }
        return String.format("已记一笔：%s", describeCurrent());
    }

    /** 供提示与日志使用的简短描述（含金额与去向）。 */
    public String describeCurrent() {
        Money money = amount.get();
        String amountText = money == null ? "" : money.format();
        return switch (type.get()) {
            case EXPENSE -> String.format("%s %s%s", amountText, nameOf(category.get()),
                    account.get() == null ? "" : " · " + account.get().name());
            case INCOME -> String.format("%s %s%s", amountText, nameOf(category.get()),
                    account.get() == null ? "" : " · " + account.get().name());
            case TRANSFER -> String.format("%s %s → %s", amountText,
                    account.get() == null ? "?" : account.get().name(),
                    targetAccount.get() == null ? "?" : targetAccount.get().name());
        };
    }

    private static String nameOf(Category category) {
        return category == null ? "（未选分类）" : category.name();
    }

    /** 可用的警示类型说明（界面据此决定图标与标题）。 */
    public static List<SaveOutcome.Warning.Kind> warningKinds() {
        return List.of(SaveOutcome.Warning.Kind.values());
    }

    /** 转账需要转入账户；收支需要分类（供界面禁用提交按钮与提示）。 */
    public Optional<String> incompleteReason() {
        if (account.get() == null) {
            return Optional.of("请选择账户");
        }
        if (amount.get() == null || !amount.get().isPositive()) {
            return Optional.of("请填写金额");
        }
        if (transfer.get()) {
            if (targetAccount.get() == null) {
                return Optional.of("请选择转入账户");
            }
        } else if (category.get() == null) {
            return Optional.of("请选择分类");
        }
        // 日期与时间也必须检查，而且**不能靠兜底**。
        // 原实现里 txnDateTime() 在日期为空时直接用"今天"、时间解析失败时直接用默认时间——
        // 用户输入 2026-02-30（那一天不存在）时，这笔账会**静默地记成今天**，
        // 与 G-48「严格解析、明确拒绝、绝不静默改数据」直接冲突。
        // 现在把"格式不对"当作"表单未填完"的一种，界面上会明确说出来。
        if (date.get() == null) {
            return Optional.of("请填写正确的记账日期（例：2026-09-15）");
        }
        if (parseTime().isEmpty()) {
            return Optional.of("请填写正确的时间（例：14:30）");
        }
        return Optional.empty();
    }

    /** 解析时间输入；解析不出来时返回空（由 {@link #incompleteReason} 提示用户）。 */
    private Optional<LocalTime> parseTime() {
        String text = timeText.get() == null ? "" : timeText.get().strip();
        try {
            return Optional.of(LocalTime.parse(text,
                    java.time.format.DateTimeFormatter.ofPattern("HH:mm")));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    /** 当前时间文本的展示形式（供界面回显"这笔记在什么时候"）。 */
    public String txnTimeText() {
        return Formatters.toDisplay(txnDateTime());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
