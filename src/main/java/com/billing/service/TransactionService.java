package com.billing.service;

import com.billing.db.TxManager;
import com.billing.domain.Account;
import com.billing.domain.AuditAction;
import com.billing.domain.AuditLog;
import com.billing.domain.BalanceEffect;
import com.billing.domain.Category;
import com.billing.domain.CategoryType;
import com.billing.domain.LedgerEffects;
import com.billing.domain.Money;
import com.billing.domain.PageResult;
import com.billing.domain.Txn;
import com.billing.domain.TxnQuery;
import com.billing.domain.TxnSource;
import com.billing.domain.TxnStatus;
import com.billing.domain.TxnType;
import com.billing.domain.TxnView;
import com.billing.infra.BusinessException;
import com.billing.infra.Formatters;
import com.billing.repository.AccountRepository;
import com.billing.repository.CategoryRepository;
import com.billing.repository.MemberRepository;
import com.billing.repository.TxnRepository;
import com.billing.security.AccessContext;
import com.billing.service.validation.ValidationResult;
import com.billing.service.validation.Validators;
import java.time.LocalDateTime;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 记账业务：支出 / 收入 / 转账 / 修改 / 作废 / 撤销作废 / 余额调整。
 *
 * <h2>两条不可违反的实现纪律</h2>
 * <ol>
 *   <li><b>余额只能由 {@link LedgerEffects} 推导</b>：新建＝应用 {@code effects(新)}；
 *       修改＝应用 {@code effects(新) − effects(旧)}；作废＝应用取反。本类没有任何
 *       "直接设置余额"的代码路径，因此 INV-1（余额可解释）与 INV-2（转账原子）不是靠小心，
 *       而是靠结构。</li>
 *   <li><b>账单与余额在同一个事务内</b>：转账的两笔余额变动、修改的差值、
 *       作废的回退都不可拆分。任一失败整体回滚，绝不留下"账单已写、余额未改"的半成品。</li>
 * </ol>
 *
 * <h2>防呆的分工：拒绝 vs 确认</h2>
 * <ul>
 *   <li><b>拒绝</b>（抛异常）：数据本身不合法——金额 ≤ 0、超上限、转账缺转入账户、
 *       分类与类型不匹配、账户已停用。这类问题改输入就能解决。</li>
 *   <li><b>确认</b>（返回 {@link SaveOutcome#needsConfirmation}）：合法但可疑——疑似重复、
 *       金额异常大、日期不合常理、余额将转负。不写库、把警示交给界面；用户点"仍然添加"后
 *       带 {@code confirmed=true} 再次提交（G-09/G-11/G-12/G-17）。</li>
 * </ol>
 * 把"确认"做成返回值而不是异常，是为了让调用方不会把"可疑"当成"非法"来处理。
 */
public final class TransactionService {

    private static final Logger log = LoggerFactory.getLogger(TransactionService.class);

    /** 计算"同分类平均金额"所需的最少样本数：少于这个数就不做倍数比较（均值没有意义）。 */
    static final int MIN_SAMPLES_FOR_AVERAGE = 5;

    // 设置键（默认值与 docs/DATABASE_DESIGN.md §5.5 一致）
    private static final String KEY_DUPLICATE_WINDOW_HOURS = "txn.duplicate.window.hours";
    private static final String KEY_DUPLICATE_SIMILARITY = "txn.duplicate.remark.similarity";
    private static final String KEY_AMOUNT_WARN_MINOR = "txn.amount.warn.minor";
    private static final String KEY_AMOUNT_WARN_MULTIPLE = "txn.amount.warn.multiple";
    private static final String KEY_NEGATIVE_BALANCE_WARN = "txn.negative.balance.warn";
    private static final String KEY_FUTURE_WARN_DAYS = "date.future.warn.days";
    private static final String KEY_MIN_YEAR = "date.min.year";
    /** G-12 的第三个条件：早于今天这么多年的日期要提醒（默认 5 年）。 */
    private static final String KEY_PAST_WARN_YEARS = "date.past.warn.years";

    private final TxnRepository txns;
    private final AccountRepository accounts;
    private final CategoryRepository categories;
    private final MemberRepository members;
    private final TxManager transactions;
    private final AuditService audit;
    private final SettingService settings;
    private final SafetySnapshotService snapshots;
    private final Clock clock;

    public TransactionService(TxnRepository txns, AccountRepository accounts,
                              CategoryRepository categories, MemberRepository members,
                              TxManager transactions, AuditService audit, SettingService settings,
                              SafetySnapshotService snapshots, Clock clock) {
        this.txns = txns;
        this.accounts = accounts;
        this.categories = categories;
        this.members = members;
        this.transactions = transactions;
        this.audit = audit;
        this.settings = settings;
        this.snapshots = snapshots;
        this.clock = java.util.Objects.requireNonNull(clock, "clock");
    }

    // =====================================================================
    // 新建
    // =====================================================================

    /**
     * 新建一笔账单（支出/收入/转账）。
     *
     * @return 已保存、或"需要确认"（不写库）；重复提交会返回原账单（G-07）
     */
    public SaveOutcome create(AccessContext actor, TransactionCommand command) {
        // G-07：幂等令牌——同一次表单提交重复进来时，不产生第二笔，也不报错
        if (command.submitToken() != null && !command.submitToken().isBlank()) {
            Optional<Txn> existing = txns.findBySubmitToken(command.submitToken());
            if (existing.isPresent()) {
            log.info("重复提交已拦截，返回已保存的账单 {}", existing.get().id());
                return SaveOutcome.duplicateSubmission(existing.get().id());
            }
        }
        validate(command);
        List<SaveOutcome.Warning> warnings = collectWarnings(command, null);
        if (!warnings.isEmpty() && !command.confirmed()) {
            return SaveOutcome.needsConfirmation(warnings);
        }

        Txn txn = build(command, null, TxnStatus.NORMAL, TxnSource.MANUAL, command.submitToken());
        long id = transactions.inTransaction(() -> {
            long newId = txns.insert(txn);
            Txn saved = txns.findById(newId).orElseThrow();
            applyEffects(LedgerEffects.effects(saved));
            audit.success(actor, AuditAction.TXN_CREATE, AuditLog.TargetType.TXN, newId, null, saved);
            return newId;
        });
        log.info("已记账：账单 {}", id);
        return SaveOutcome.saved(id);
    }

    // =====================================================================
    // 导入批量写入（阶段 12）
    // =====================================================================

    /**
     * 把解析并校验过的行写成账单（BR-903：调用方负责把它们放进<b>一个事务</b>里）。
     *
     * <p>与手动记账共用同一套余额效应推导（{@link LedgerEffects}），因此导入后的余额与手工记账
     * 没有任何区别；差别只有两点，都是刻意的：
     * <ol>
     *   <li><b>不弹交互式警示</b>：这些行已经在预览页给用户看过有效/警告/错误了；</li>
     *   <li><b>不逐笔写审计</b>：一次导入是一个用户动作，审计写一条就够（由 {@code ImportService} 写），
     *       否则一千笔账单会往操作日志里灌一千条，让日志彻底没法看。追溯靠的是每笔账单上的
     *       {@code import_batch_id}。</li>
     * </ol>
     *
     * @return 生成的账单 id（顺序与传入行一致）
     */
    public List<Long> importRows(List<com.billing.domain.ParsedTxn> rows, long batchId) {
        // 导入的每一行都要过一遍与"手工记一笔"相同的业务校验。
        //
        // 原实现直接构造 Txn 并插入、顺手改余额——**完全绕过 validate()**。
        // 于是只要解析阶段没拦住（例如用映射里的默认账户/分类，而它在映射保存之后被停用），
        // 就能把账单写进已停用的账户、或用收入分类记一笔支出。
        // 数据库的 CHECK 与触发器只是最后一道兜底，业务规则不该指望它们。
        // 这里先整体校验、再整体写入：任一行不合法就整批拒绝，不会留下写了一半的批次。
        List<String> problems = new ArrayList<>();
        for (com.billing.domain.ParsedTxn row : rows) {
            try {
                validate(toCommand(row));
            } catch (com.billing.infra.AppException invalid) {
                problems.add(String.format("第 %d 行：%s", row.sourceRowNumber(),
                        invalid.userMessage()));
            }
        }
        if (!problems.isEmpty()) {
            throw new com.billing.infra.ValidationException(List.of(
                    new com.billing.infra.ValidationException.FieldError("import",
                            String.format("有 %d 行不符合记账规则，整批未导入。%s",
                                    problems.size(), String.join("；", problems)))));
        }
        List<Long> ids = new ArrayList<>(rows.size());
        for (com.billing.domain.ParsedTxn row : rows) {
            Txn txn = new Txn(null, row.type(), row.amount(), row.accountId(), null, row.categoryId(),
                    row.memberId(), row.txnTime(), row.remark(), TxnStatus.NORMAL, null, null,
                    TxnSource.IMPORT, batchId, null, null, null);
            long id = txns.insert(txn);
            Txn saved = txns.findById(id).orElseThrow();
            applyEffects(LedgerEffects.effects(saved));
            ids.add(id);
        }
        log.info("导入写入完成：{} 笔（批次 {}）", ids.size(), batchId);
        return ids;
    }

    // =====================================================================
    // 由固定账单草稿确认入账（阶段 10）
    // =====================================================================

    /**
     * 由固定账单草稿确认生成账单（BR-805）。
     *
     * <p>与手动记账的差别只有两点，且都是刻意的：
     * <ol>
     *   <li><b>不弹"需要确认"</b>：用户已经在待确认页面看着这笔草稿点了确认，
     *       再来一次"疑似重复"只会训练用户闭眼点确认；</li>
     *   <li><b>令牌是确定性的</b>（由草稿 id 生成）：同一草稿重复确认时，
     *       令牌相同 → 查到已生成的账单直接返回，绝不产生第二笔。这是数据库
     *       {@code UNIQUE(submit_token)} 之上的第二层，{@code UNIQUE(confirmed_txn_id)} 之上的第三层。</li>
     * </ol>
     * 校验、余额效应与审计仍然完全复用同一套代码（{@code validate} / {@code LedgerEffects} / 审计），
     * 因此固定账单入账后的余额与手动记账没有任何区别。
     *
     * @return 生成的账单 id（重复确认时返回首次生成的那一笔）
     */
    public long createFromRecurring(AccessContext actor, TransactionCommand command, String submitToken) {
        Optional<Txn> already = txns.findBySubmitToken(submitToken);
        if (already.isPresent()) {
            log.info("固定账单重复确认已拦截，返回既有账单 {}", already.get().id());
            return already.get().id();
        }
        validate(command);
        Txn txn = build(command, null, TxnStatus.NORMAL, TxnSource.RECURRING, submitToken);
        long id = transactions.inTransaction(() -> {
            long newId = txns.insert(txn);
            Txn saved = txns.findById(newId).orElseThrow();
            applyEffects(LedgerEffects.effects(saved));
            audit.success(actor, AuditAction.TXN_CREATE, AuditLog.TargetType.TXN, newId, null, saved);
            return newId;
        });
        log.info("固定账单已确认入账：账单 {}", id);
        return id;
    }

    /** 由草稿确认生成账单时使用的确定性令牌（同一草稿永远得到同一个令牌）。 */
    public static String recurringToken(long occurrenceId) {
        return "RECURRING:" + occurrenceId;
    }

    // =====================================================================
    // 修改
    // =====================================================================

    /**
     * 修改账单：按"旧效应 → 新效应"的差值调整余额（BR-306）。
     *
     * <p>差值算法一次覆盖四种修改：改金额、换账户、改类型、转账方向互换——
     * 它们都只是两个效应集合之差，因此不存在"换了账户却只在新账户上应用了效应"这类漏洞。
     */
    public SaveOutcome update(AccessContext actor, long txnId, TransactionCommand command) {
        Txn existing = require(txnId);
        if (existing.isVoid()) {
            throw new BusinessException("这笔账单已作废，不能直接修改。",
                    "如果确实要改，请先「撤销作废」，修改后再作废（或直接废弃这笔并重新记一笔）。");
        }
        validate(command);
        List<SaveOutcome.Warning> warnings = collectWarnings(command, txnId);
        if (!warnings.isEmpty() && !command.confirmed()) {
            return SaveOutcome.needsConfirmation(warnings);
        }

        Txn updated = build(command, existing, TxnStatus.NORMAL, existing.source(),
                existing.submitToken());
        transactions.inTransaction(() -> {
            if (!txns.update(updated)) {
                throw new BusinessException("这笔账单已不存在，可能已被删除。", "请刷新列表后重试。");
            }
            applyEffects(LedgerEffects.difference(existing, updated));
            audit.success(actor, AuditAction.TXN_UPDATE, AuditLog.TargetType.TXN, txnId, existing, updated);
            return null;
        });
        log.info("已修改账单 {}", txnId);
        return SaveOutcome.saved(txnId);
    }

    // =====================================================================
    // 作废 / 撤销作废
    // =====================================================================

    /**
     * 作废账单（BR-309/310）：必须填原因；反向应用余额效应；记录留痕。
     */
    public void voidTxn(AccessContext actor, long txnId, String reason) {
        ValidationResult validation = new ValidationResult();
        if (reason == null || reason.isBlank()) {
            validation.reject("voidReason", "请填写作废原因（例如：记错了、重复记账）");
        } else if (reason.strip().length() > Validators.MAX_REMARK_LENGTH) {
            validation.reject("voidReason", String.format("作废原因最多 %d 个字",
                    Validators.MAX_REMARK_LENGTH));
        }
        validation.throwIfInvalid();

        Txn existing = require(txnId);
        if (existing.isVoid()) {
            throw new BusinessException("这笔账单已经是作废状态。", "无需再次作废。");
        }
        LocalDateTime voidedAt = now();
        transactions.inTransaction(() -> {
            if (!txns.markVoid(txnId, reason.strip(), voidedAt)) {
                // 影响行数为 0 说明它已被并发作废：明确报错，绝不静默成功（BR-318）
                throw new BusinessException("这笔账单已被作废，本次没有重复处理。", "请刷新列表查看最新状态。");
            }
            applyEffects(LedgerEffects.reversed(existing));
            audit.success(actor, AuditAction.TXN_VOID, AuditLog.TargetType.TXN, txnId,
                    Map.of("status", existing.status().dbValue(), "amount", existing.amountMinor().format()),
                    Map.of("status", TxnStatus.VOID.dbValue(), "voidReason", reason.strip()));
            return null;
        });
        log.info("已作废账单 {}", txnId);
    }

    /** 撤销作废（BR-312）：恢复为正常并重新应用余额效应。 */
    public void unvoid(AccessContext actor, long txnId) {
        Txn existing = require(txnId);
        if (!existing.isVoid()) {
            throw new BusinessException("这笔账单没有作废，无需撤销。");
        }
        transactions.inTransaction(() -> {
            if (!txns.unvoid(txnId)) {
                throw new BusinessException("这笔账单状态已变化，本次没有处理。", "请刷新列表后重试。");
            }
            Txn restored = txns.findById(txnId).orElseThrow();
            applyEffects(LedgerEffects.effects(restored));
            audit.success(actor, AuditAction.TXN_UNVOID, AuditLog.TargetType.TXN, txnId,
                    Map.of("status", TxnStatus.VOID.dbValue(), "voidReason",
                            existing.voidReason() == null ? "" : existing.voidReason()),
                    Map.of("status", TxnStatus.NORMAL.dbValue()));
            return null;
        });
        log.info("已撤销作废账单 {}", txnId);
    }

    // =====================================================================
    // 余额调整
    // =====================================================================

    /**
     * 余额调整（BR-404）：把账户余额改到用户填写的"实际余额"。
     *
     * <p>实现方式是<b>生成一笔账单</b>（系统分类「余额调整」，{@code exclude_from_stats=1}），
     * 而不是直接 UPDATE 余额——这样余额仍然完全由流水推导（INV-1），
     * 且这笔调整会出现在账户流水里、可被查询、可被作废。它不计入收支统计（INV-5）。
     *
     * <p>差额在<b>事务内</b>计算：连续两次提交同一个"实际余额"时，第二次的差额为 0，
     * 会被拒绝为"无需调整"——因此余额调整天然不会被重复执行。
     */
    public SaveOutcome adjustBalance(AccessContext actor, long accountId, Money actualBalance, String remark) {
        if (actualBalance == null) {
            throw new BusinessException("请输入账户的实际余额。");
        }
        Account account = accounts.findById(accountId)
                .orElseThrow(() -> new BusinessException("找不到该账户，可能已被删除。", "请刷新列表后重试。"));

        return transactions.inTransaction(() -> {
            Account current = accounts.findById(accountId).orElseThrow();
            Money delta = actualBalance.subtract(current.balanceMinor());
            if (delta.isZero()) {
                throw new BusinessException(String.format("「%s」的系统余额已经是 %s，无需调整。",
                        current.name(), current.balanceMinor().format()));
            }
            CategoryType side = delta.isPositive() ? CategoryType.INCOME : CategoryType.EXPENSE;
            Category category = categories.findByNameAndParent("余额调整", side, null)
                    .orElseThrow(() -> new BusinessException("找不到系统分类「余额调整」，数据库可能不完整。",
                            "请到「数据安全」执行数据库检查。"));
            Txn txn = new Txn(null, delta.isPositive() ? TxnType.INCOME : TxnType.EXPENSE,
                    delta.abs(), accountId, null, category.id(), null, now(),
                    remark == null || remark.isBlank()
                            ? String.format("余额调整：系统 %s → 实际 %s",
                                    current.balanceMinor().format(), actualBalance.format())
                            : remark.strip(),
                    TxnStatus.NORMAL, null, null, TxnSource.ADJUSTMENT, null, null, null, null);
            long id = txns.insert(txn);
            Txn saved = txns.findById(id).orElseThrow();
            applyEffects(LedgerEffects.effects(saved));
            audit.success(actor, AuditAction.BALANCE_ADJUST, AuditLog.TargetType.ACCOUNT, accountId,
                    Map.of("systemBalanceMinor", current.balanceMinor().toMinor()),
                    Map.of("actualBalanceMinor", actualBalance.toMinor(),
                            "deltaMinor", delta.toMinor(), "txnId", id));
            log.info("余额调整已完成：账单 {}", id);
            return SaveOutcome.saved(id);
        });
    }


    // =====================================================================
    // 批量作废（P-07）
    // =====================================================================

    /**
     * 批量作废账单（G-31）。
     *
     * <p>三条保护一个都不能少：
     * <ol>
     *   <li><b>事前快照</b>——批量操作是"一次误点影响很多笔"的典型场景，快照失败则整个操作中止；</li>
     *   <li><b>单事务</b>——要么全部作废、要么全都不作废，不留下"作废了一半"的状态；</li>
     *   <li><b>逐笔反向效应</b>——每笔的余额回退仍由 {@code LedgerEffects} 推导，
     *       批量只是把多次调用放进一个事务，没有另写一套算法。</li>
     * </ol>
     *
     * @return 实际作废的笔数（可能小于传入数量：期间已被作废的会被跳过并计入 skipped）
     */
    public BatchVoidResult voidBatch(AccessContext actor, List<Long> txnIds, String reason) {
        return voidBatch(actor, txnIds, reason, null);
    }

    /**
     * 批量作废（可复用调用方已经做好的快照）。
     *
     * <p>导入撤销就是"整批作废"，因此复用这一套逻辑而不是另写一份：
     * 反向效应、逐笔审计、跳过已作废的处理完全一致。
     *
     * @param existingSnapshot 调用方已生成的快照；为 null 时本方法自己生成一份
     */
    public BatchVoidResult voidBatch(AccessContext actor, List<Long> txnIds, String reason, java.nio.file.Path existingSnapshot) {
        ValidationResult validation = new ValidationResult();
        if (txnIds == null || txnIds.isEmpty()) {
            validation.reject("selection", "请先选择要作废的账单");
        }
        if (reason == null || reason.isBlank()) {
            validation.reject("voidReason", "请填写作废原因（例如：重复记账、导入错误）");
        }
        validation.throwIfInvalid();

        List<Long> targets = txnIds.stream().distinct().toList();
        java.nio.file.Path snapshot = existingSnapshot != null
                ? existingSnapshot : snapshots.beforeOperation("BATCH");
        LocalDateTime voidedAt = now();

        // **整批一个事务**：要么整批都作废，要么一笔都不作废。
        // 原实现在循环里逐笔开事务，中途失败会留下"作废了一半"的账本——
        // 而用户只看到一句失败提示，不知道究竟动了哪几笔。
        // （跳过"已作废/不存在"的账单是正常的幂等行为，不是失败，因此不计入错误。）
        // 事务管理器支持嵌套：循环里那几处 inTransaction 会并入这个外层事务。
        BatchVoidResult result = transactions.inTransaction(() -> {
            int voided = 0;
            int skipped = 0;
            for (Long txnId : targets) {
                Txn existing = txns.findById(txnId).orElse(null);
                if (existing == null || existing.isVoid()) {
                    skipped++;
                    continue;
                }
                boolean changed = transactions.inTransaction(() -> {
                    if (!txns.markVoid(txnId, reason.strip(), voidedAt)) {
                        return false;
                    }
                    applyEffects(LedgerEffects.reversed(existing));
                    audit.success(actor, AuditAction.TXN_BATCH_VOID, AuditLog.TargetType.TXN, txnId,
                            Map.of("status", existing.status().dbValue(),
                                    "amount", existing.amountMinor().format()),
                            Map.of("status", TxnStatus.VOID.dbValue(), "voidReason", reason.strip(),
                                    "snapshot", snapshot.getFileName().toString(),
                                    "batchSize", targets.size()));
                    return true;
                });
                if (changed) {
                    voided++;
                } else {
                    skipped++;
                }
            }
            return new BatchVoidResult(voided, skipped, snapshot);
        });
        log.info("批量作废完成：成功 {} 笔、跳过 {} 笔（快照 {}）",
                result.voided(), result.skipped(), snapshot.getFileName());
        return result;
    }

    /** 批量作废的结果。 */
    public record BatchVoidResult(int voided, int skipped, java.nio.file.Path snapshot) {

        public String describe() {
            if (skipped == 0) {
                return String.format("已作废 %d 笔账单（已生成快照 %s，可用于误操作后恢复）",
                        voided, snapshot.getFileName());
            }
            return String.format("已作废 %d 笔，跳过 %d 笔（已被作废或不存在）",
                    voided, skipped);
        }
    }

    // =====================================================================
    // 查询
    // =====================================================================

    public Txn require(long txnId) {
        return txns.findById(txnId)
                .orElseThrow(() -> new BusinessException("找不到这笔账单，可能已被删除。", "请刷新列表后重试。"));
    }

    /** 账单详情（含账户名、分类路径、成员名）。 */
    public TxnView detail(long txnId) {
        return txns.findViewById(txnId)
                .orElseThrow(() -> new BusinessException("找不到这笔账单。", "请刷新列表后重试。"));
    }

    /** 账单列表（分页、筛选、排序）。 */
    public PageResult<TxnView> search(TxnQuery query) {
        return txns.search(query);
    }

    /**
     * 列表页脚合计：当前筛选条件下的全部行（含余额调整与转账）。
     *
     * <p>它回答"这一屏列出来的账单加起来是多少"，与统计口径是两件事，见
     * {@code TxnRepository.sumListedByType} 的说明。
     */
    public List<TxnRepository.AmountByType> listedTotals(TxnQuery query) {
        return txns.sumListedByType(query);
    }

    /**
     * 统计口径合计（INV-5）：只含"收入/支出且计入统计"的账单。
     *
     * <p>Dashboard 的"本月收入/本月支出"与报表都用它——余额调整与转账绝不能被算进来。
     */
    public List<TxnRepository.AmountByType> statsTotals(java.time.LocalDate from,
                                                       java.time.LocalDate to) {
        return txns.sumStatsByType(from, to);
    }

    /** 指定月份的统计口径合计（总览与月报的常用入口）。 */
    public List<TxnRepository.AmountByType> statsTotalsForMonth(java.time.LocalDate anyDayInMonth) {
        java.time.LocalDate first = anyDayInMonth.withDayOfMonth(1);
        return txns.sumStatsByType(first, first.withDayOfMonth(first.lengthOfMonth()));
    }

    /** 某笔账单的修改/作废轨迹（账单详情页的时间线）。 */
    public List<AuditLog> history(long txnId) {
        return audit.historyOf(AuditLog.TargetType.TXN, txnId);
    }

    // =====================================================================
    // 校验与警示
    // =====================================================================

    /** 拒绝式校验：数据本身不合法时抛出字段级错误。 */
    private void validate(TransactionCommand command) {
        ValidationResult result = new ValidationResult();
        if (command.type() == null) {
            result.reject("type", "请选择账单类型");
        }
        Validators.amount(result, command.amount());
        Validators.txnTime(result, command.txnTime());
        Validators.remark(result, command.remark());

        if (command.type() != null) {
            requireActiveAccount(result, command.accountId(), "account");
            if (command.isTransfer()) {
                if (command.targetAccountId() == null) {
                    result.reject("targetAccount", "请选择转入账户");
                } else {
                    requireActiveAccount(result, command.targetAccountId(), "targetAccount");
                    if (command.targetAccountId().equals(command.accountId())) {
                        result.reject("targetAccount", "转出与转入不能是同一个账户");
                    }
                }
                if (command.categoryId() != null) {
                    result.reject("category", "转账不需要分类");
                }
            } else {
                if (command.categoryId() == null) {
                    result.reject("category", "请选择分类");
                } else {
                    Category category = categories.findById(command.categoryId()).orElse(null);
                    if (category == null) {
                        result.reject("category", "该分类不存在，请重新选择");
                    } else if (!category.type().matches(command.type())) {
                        result.reject("category", String.format("「%s」是%s分类，不能用于%s",
                                category.name(), category.type().label(), command.type().label()));
                    } else if (!category.isSelectable()) {
                        result.reject("category", String.format("「%s」已停用，请重新选择分类", category.name()));
                    }
                }
            }
        }
        if (command.memberId() != null) {
            members.findById(command.memberId()).ifPresent(member -> {
                if (!member.isSelectable()) {
                    result.reject("member", String.format("成员「%s」已停用，请重新选择", member.name()));
                }
            });
        }
        result.throwIfInvalid();
    }

    private void requireActiveAccount(ValidationResult result, long accountId, String field) {
        accounts.findById(accountId).ifPresentOrElse(account -> {
            if (!account.isSelectable()) {
                result.reject(field, String.format("账户「%s」已停用，请重新选择账户", account.name()));
            }
        }, () -> result.reject(field, "该账户不存在，请重新选择"));
    }

    /** 把导入解析出的一行转成命令，只为了让它与手工记账走同一套 {@link #validate}。 */
    private static TransactionCommand toCommand(com.billing.domain.ParsedTxn row) {
        return new TransactionCommand(row.type(), row.amount(), row.accountId(), null,
                row.categoryId(), row.memberId(), row.txnTime(), row.remark(),
                "import-row-" + row.sourceRowNumber(), false);
    }

    /**
     * 收集"需要用户确认"的警示（不阻断）。
     *
     * @param skipTxnId 修改场景下要排除自身，避免"把账单改成原样"被判为重复
     */
    private List<SaveOutcome.Warning> collectWarnings(TransactionCommand command, Long skipTxnId) {
        List<SaveOutcome.Warning> warnings = new ArrayList<>();
        findDuplicate(command, skipTxnId).ifPresent(warnings::add);
        abnormalAmount(command).ifPresent(warnings::add);
        abnormalDate(command).ifPresent(warnings::add);
        negativeBalance(command, skipTxnId).ifPresent(warnings::add);
        return warnings;
    }

    /** G-09：同类型 + 同金额 + 同账户 + 时间窗内 + 备注相似 → 提示疑似重复。 */
    private Optional<SaveOutcome.Warning> findDuplicate(TransactionCommand command, Long skipTxnId) {
        if (command.amount() == null || command.txnTime() == null) {
            return Optional.empty();
        }
        int windowHours = settings.getInt(KEY_DUPLICATE_WINDOW_HOURS, 24);
        int threshold = settings.getInt(KEY_DUPLICATE_SIMILARITY, 60);
        List<TxnView> candidates = txns.findSimilar(command.accountId(), command.amount(),
                command.txnTime(), windowHours, 5);
        for (TxnView candidate : candidates) {
            if (skipTxnId != null && candidate.txn().id().equals(skipTxnId)) {
                continue;
            }
            if (candidate.txn().txnType() != command.type()) {
                continue;
            }
            double similarity = remarkSimilarity(command.remark(), candidate.txn().remark());
            if (similarity * 100 >= threshold) {
                return Optional.of(SaveOutcome.Warning.duplicate(
                        String.format("%s %s 的记法看起来和下面这笔很像：%s %s%s",
                                Formatters.toDisplay(candidate.txn().txnTime()),
                                candidate.accountPath(), candidate.txn().amountMinor().format(),
                                candidate.categoryPath().isEmpty() ? "" : candidate.categoryPath() + " ",
                                candidate.txn().remark() == null ? "" : "「" + candidate.txn().remark() + "」"),
                        candidate));
            }
        }
        return Optional.empty();
    }

    /** G-11：金额超过阈值，或远高于同分类历史均值。 */
    private Optional<SaveOutcome.Warning> abnormalAmount(TransactionCommand command) {
        if (command.amount() == null) {
            return Optional.empty();
        }
        long threshold = settings.getInt(KEY_AMOUNT_WARN_MINOR, 100_000_000);
        if (command.amount().toMinor() > threshold) {
            return Optional.of(SaveOutcome.Warning.of(SaveOutcome.Warning.Kind.ABNORMAL_AMOUNT,
                    String.format("这笔金额是 %s，超过了大额提醒线 %s。请确认没有多按或少按一个 0。",
                            command.amount().format(), Money.ofMinor(threshold).format())));
        }
        if (command.categoryId() != null) {
            TxnRepository.CategoryAmountStats stats = txns.categoryAmountStats(command.categoryId());
            int multiple = settings.getInt(KEY_AMOUNT_WARN_MULTIPLE, 10);
            if (stats.count() >= MIN_SAMPLES_FOR_AVERAGE && stats.averageMinor() > 0
                    && command.amount().toMinor() > stats.averageMinor() * multiple) {
                return Optional.of(SaveOutcome.Warning.of(SaveOutcome.Warning.Kind.ABNORMAL_AMOUNT,
                        String.format("这个分类的历史平均是 %s（%d 笔），本笔 %s 明显偏大。",
                                Money.ofMinor(stats.averageMinor()).format(), stats.count(),
                                command.amount().format())));
            }
        }
        return Optional.empty();
    }

    /** G-12：未来日期与过于久远的日期。 */
    private Optional<SaveOutcome.Warning> abnormalDate(TransactionCommand command) {
        if (command.txnTime() == null) {
            return Optional.empty();
        }
        LocalDateTime now = now();
        int futureDays = settings.getInt(KEY_FUTURE_WARN_DAYS, 1);
        if (command.txnTime().isAfter(now.plusDays(futureDays))) {
            return Optional.of(SaveOutcome.Warning.of(SaveOutcome.Warning.Kind.ABNORMAL_DATE,
                    String.format("这笔账单的时间是 %s，在未来。请确认年份与日期没有填错。",
                            Formatters.toDisplay(command.txnTime()))));
        }
        int minYear = settings.getInt(KEY_MIN_YEAR, 2000);
        if (command.txnTime().getYear() < minYear) {
            return Optional.of(SaveOutcome.Warning.of(SaveOutcome.Warning.Kind.ABNORMAL_DATE,
                    String.format("这笔账单的时间是 %d 年，比 %d 年还早。请确认年份没有填错。",
                            command.txnTime().getYear(), minYear)));
        }
        // G-12 的第三个条件：早于今天 5 年。
        // 这一条此前没有实现（只做了"未来"与"年份 < 2000"两个分支）——
        // 而"2015 年 3 月"这种输入既不在未来、年份也大于 2000，于是被静默接受；
        // 它多半是本想输 2025 却少按了一个键。
        int pastYears = settings.getInt(KEY_PAST_WARN_YEARS, 5);
        if (pastYears > 0 && command.txnTime().isBefore(now.minusYears(pastYears))) {
            return Optional.of(SaveOutcome.Warning.of(SaveOutcome.Warning.Kind.ABNORMAL_DATE,
                    String.format("这笔账单的时间是 %s，比今天早 %d 年以上。请确认年份没有填错。",
                            Formatters.toDisplay(command.txnTime()), pastYears)));
        }
        return Optional.empty();
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).withNano(0);
    }

    /** G-17：这笔操作会让某个账户余额变成负数。 */
    private Optional<SaveOutcome.Warning> negativeBalance(TransactionCommand command, Long skipTxnId) {
        if (!settings.getBoolean(KEY_NEGATIVE_BALANCE_WARN, true)) {
            return Optional.empty();
        }
        List<BalanceEffect> effects = effectsFor(command, skipTxnId);
        for (BalanceEffect effect : effects) {
            Account account = accounts.findById(effect.accountId()).orElse(null);
            if (account == null) {
                continue;
            }
            long after = account.balanceMinor().toMinor() + effect.deltaMinor();
            if (after < 0 && account.balanceMinor().toMinor() >= 0) {
                return Optional.of(SaveOutcome.Warning.of(SaveOutcome.Warning.Kind.NEGATIVE_BALANCE,
                        String.format("操作后「%s」的余额会变成 %s。如果这是真实的（例如信用卡或垫付），可以继续。",
                                account.name(), Money.ofMinor(after).format())));
            }
        }
        return Optional.empty();
    }

    /** 计算某个命令将要应用的余额效应（新建或修改）。 */
    private List<BalanceEffect> effectsFor(TransactionCommand command, Long skipTxnId) {
        Txn candidate = build(command, skipTxnId == null ? null : txns.findById(skipTxnId).orElse(null),
                TxnStatus.NORMAL, TxnSource.MANUAL, null);
        if (skipTxnId == null) {
            return LedgerEffects.effects(candidate);
        }
        return txns.findById(skipTxnId)
                .map(existing -> LedgerEffects.difference(existing, candidate))
                .orElseGet(() -> LedgerEffects.effects(candidate));
    }

    /** 应用余额效应（事务内调用）。 */
    private void applyEffects(List<BalanceEffect> effects) {
        for (BalanceEffect effect : effects) {
            accounts.applyBalanceDelta(effect.accountId(), effect.deltaMinor());
        }
    }

    /** 由命令构造账单实体（新建时 existing 为 null）。 */
    private Txn build(TransactionCommand command, Txn existing, TxnStatus status, TxnSource source,
                      String submitToken) {
        return new Txn(existing == null ? null : existing.id(), command.type(), command.amount(),
                command.accountId(), command.targetAccountId(), command.categoryId(),
                command.memberId(), command.txnTime(), command.remark(), status, null, null, source,
                existing == null ? null : existing.importBatchId(), submitToken,
                existing == null ? null : existing.createdAt(),
                existing == null ? null : existing.updatedAt());
    }

    /**
     * 备注相似度（0~1），用于重复检测。
     *
     * <p>规则刻意简单可解释，并针对中文短备注做了取舍：
     * <ol>
     *   <li>都为空 → 完全相同（1.0）；</li>
     *   <li>一方为空 → 不同（0.0）——否则"空备注的账单"会互相判为重复；</li>
     *   <li>一方包含另一方（较短者 ≥ 2 字）→ 视为高度相似。<b>这是刻意的偏宽松</b>：
     *       家庭记账里"超市采购"与"超市采购（含水果）"就是同一件事，而按编辑距离只有 0.44，
     *       会漏报真正的重复；反之"买菜"与"买水果"并不包含，仍不会被误判。
     *       偏宽松可以接受，因为重复提示<b>从不阻断</b>保存（G-09），最坏情况只是多问一次；</li>
     *   <li>其余情况 → 按编辑距离归一化。</li>
     * </ol>
     */
    static double remarkSimilarity(String left, String right) {
        String a = left == null ? "" : left.strip();
        String b = right == null ? "" : right.strip();
        if (a.isEmpty() && b.isEmpty()) {
            return 1.0;
        }
        if (a.isEmpty() || b.isEmpty()) {
            return 0.0;
        }
        if (a.equalsIgnoreCase(b)) {
            return 1.0;
        }
        String shorter = a.length() <= b.length() ? a : b;
        String longer = a.length() <= b.length() ? b : a;
        if (shorter.length() >= 2 && longer.contains(shorter)) {
            return 1.0;
        }
        return 1.0 - (double) editDistance(a, b) / longer.length();
    }

    private static int editDistance(String left, String right) {
        int[] previous = new int[right.length() + 1];
        int[] current = new int[right.length() + 1];
        for (int j = 0; j <= right.length(); j++) {
            previous[j] = j;
        }
        for (int i = 1; i <= left.length(); i++) {
            current[0] = i;
            for (int j = 1; j <= right.length(); j++) {
                int cost = left.charAt(i - 1) == right.charAt(j - 1) ? 0 : 1;
                current[j] = Math.min(Math.min(current[j - 1] + 1, previous[j] + 1),
                        previous[j - 1] + cost);
            }
            int[] swap = previous;
            previous = current;
            current = swap;
        }
        return previous[right.length()];
    }
}
