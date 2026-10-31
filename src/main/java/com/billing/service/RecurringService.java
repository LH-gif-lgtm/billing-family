package com.billing.service;

import com.billing.db.TxManager;
import com.billing.domain.Account;
import com.billing.domain.AuditAction;
import com.billing.domain.AuditLog;
import com.billing.domain.Category;
import com.billing.domain.CategoryType;
import com.billing.domain.Money;
import com.billing.domain.OccurrenceStatus;
import com.billing.domain.RecurrenceFrequency;
import com.billing.domain.RecurringOccurrence;
import com.billing.domain.RecurringRule;
import com.billing.domain.RecurringStatus;
import com.billing.domain.Txn;
import com.billing.domain.TxnType;
import com.billing.infra.BusinessException;
import com.billing.infra.Formatters;
import com.billing.repository.AccountRepository;
import com.billing.repository.CategoryRepository;
import com.billing.repository.MemberRepository;
import com.billing.repository.RecurringOccurrenceRepository;
import com.billing.repository.RecurringRuleRepository;
import com.billing.security.AccessContext;
import com.billing.repository.TxnRepository;
import com.billing.service.validation.ValidationResult;
import com.billing.service.validation.Validators;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 固定账单业务（BR-801 ~ BR-814）：房租、宽带、房贷这类周期性账单。
 *
 * <h2>核心安全设计：到期只生成草稿，绝不自动入账（BR-802）</h2>
 * 水电费每月不一样、房租可能提前退租。自动入账意味着用户必须去"修改"一笔根本没发生过的账单，
 * 而且账户余额会在用户没看的时候变化——这比"多点一下确认"糟糕得多。
 * 因此本类的生成流程只写 {@code recurring_occurrence}（状态 PENDING），
 * <b>不产生任何账单、不动任何余额</b>；账单只在用户确认时才由
 * {@link TransactionService#createFromRecurring} 生成。
 *
 * <h2>幂等是三层叠加的</h2>
 * <ol>
 *   <li>生成前先看 {@code next_due_date}，只推进不重复；</li>
 *   <li>{@code UNIQUE(rule_id, due_date)}：即使同一期被生成两次，第二次也写不进去
 *       （{@code insertIfAbsent} 返回 false，计入"已存在"而不是报错）；</li>
 *   <li>确认时的确定性令牌 + {@code UNIQUE(confirmed_txn_id)}：同一草稿不可能产生两笔账单。</li>
 * </ol>
 */
public final class RecurringService {

    private static final Logger log = LoggerFactory.getLogger(RecurringService.class);

    /** 单规则单轮生成上限的设置键（BR-810）。 */
    private static final String KEY_GENERATE_MAX = "recurring.generate.max.per.run";

    /** 默认单轮上限（BR-810）。 */
    static final int DEFAULT_GENERATE_MAX = 12;

    /** 草稿保留天数：超过这个天数仍未处理的草稿可以被用户主动清理（BR-802 的配套，不自动执行）。 */
    static final int DEFAULT_EXPIRE_DAYS = 90;

    private final RecurringRuleRepository rules;
    private final RecurringOccurrenceRepository occurrences;
    private final AccountRepository accounts;
    private final CategoryRepository categories;
    private final MemberRepository members;
    private final TxnRepository txns;
    private final TransactionService transactionService;
    private final TxManager transactions;
    private final AuditService audit;
    private final SettingService settings;
    private final Clock clock;

    public RecurringService(RecurringRuleRepository rules, RecurringOccurrenceRepository occurrences,
                            AccountRepository accounts, CategoryRepository categories,
                            MemberRepository members, TxnRepository txns,
                            TransactionService transactionService, TxManager transactions,
                            AuditService audit, SettingService settings, Clock clock) {
        this.rules = rules;
        this.occurrences = occurrences;
        this.accounts = accounts;
        this.categories = categories;
        this.members = members;
        this.txns = txns;
        this.transactionService = transactionService;
        this.transactions = transactions;
        this.audit = audit;
        this.settings = settings;
        this.clock = java.util.Objects.requireNonNull(clock, "clock");
    }

    // =====================================================================
    // 规则维护
    // =====================================================================

    /** 新建规则；下次到期日＝开始日期。返回其 id。 */
    public long createRule(AccessContext actor, String name, TxnType txnType, Money amount, long accountId,
                           Long categoryId, Long memberId, RecurrenceFrequency frequency,
                           int intervalCount, LocalDate startDate, LocalDate endDate, String remark) {
        validateRule(name, txnType, amount, accountId, categoryId, memberId, frequency,
                intervalCount, startDate, endDate, remark);
        RecurringRule rule = RecurringRule.create(name.strip(), txnType, amount, accountId,
                categoryId, memberId, frequency, intervalCount, startDate, endDate,
                blankToNull(remark));
        long id = transactions.inTransaction(() -> {
            long newId = rules.insert(rule);
            audit.success(actor, AuditAction.RECURRING_CREATE, AuditLog.TargetType.RECURRING_RULE, newId, null,
                    Map.of("name", rule.name(), "amountMinor", amount.toMinor(),
                            "frequency", frequency.dbValue(), "interval", intervalCount,
                            "startDate", startDate.toString()));
            return newId;
        });
        log.info("已新增固定账单 {}", id);
        return id;
    }

    /**
     * 修改规则。
     *
     * <p>已生成的草稿是<b>快照</b>，不受影响（BR-812）：待确认列表里那些金额不会因为改了规则而变。
     * 尚未生成的期次用新金额——这才是用户改规则的意图。
     */
    public void updateRule(AccessContext actor, long ruleId, String name, TxnType txnType, Money amount, long accountId,
                           Long categoryId, Long memberId, RecurrenceFrequency frequency,
                           int intervalCount, LocalDate startDate, LocalDate endDate, String remark) {
        RecurringRule existing = requireRule(ruleId);
        validateRule(name, txnType, amount, accountId, categoryId, memberId, frequency,
                intervalCount, startDate, endDate, remark);

        // 周期配置变了就按新配置重排下次到期日；只改金额/账户时保留原有进度
        boolean scheduleChanged = !frequency.equals(existing.frequency())
                || intervalCount != existing.intervalCount()
                || !startDate.equals(existing.startDate())
                || !java.util.Objects.equals(endDate, existing.endDate());
        LocalDate nextDue = scheduleChanged
                ? nextDueFromNewSchedule(startDate, endDate, frequency, intervalCount, existing)
                : existing.nextDueDate();

        RecurringRule updated = existing
                .withName(name.strip(), blankToNull(remark))
                .withTemplate(amount, accountId, categoryId, memberId, blankToNull(remark))
                .withSchedule(frequency, intervalCount, startDate, endDate, nextDue);
        transactions.inTransaction(() -> {
            rules.update(updated);
            audit.success(actor, AuditAction.RECURRING_UPDATE, AuditLog.TargetType.RECURRING_RULE, ruleId,
                    Map.of("name", existing.name(), "amountMinor", existing.amount().toMinor(),
                            "nextDueDate", existing.nextDueDate().toString()),
                    Map.of("name", updated.name(), "amountMinor", updated.amount().toMinor(),
                            "nextDueDate", updated.nextDueDate().toString()));
            return null;
        });
        log.info("已修改固定账单 {}", ruleId);
    }

    /** 暂停：不再生成草稿，已生成的待确认草稿仍然保留（用户仍可处理）。 */
    public void pause(AccessContext actor, long ruleId) {
        RecurringRule existing = requireRule(ruleId);
        if (existing.isPaused()) {
            throw new BusinessException(String.format("「%s」已经是暂停状态。", existing.name()));
        }
        if (existing.isEnded()) {
            throw new BusinessException(String.format("「%s」已经结束，不能暂停。", existing.name()),
                    "如果需要继续，请新建一条规则。");
        }
        changeStatus(actor, existing, RecurringStatus.PAUSED);
    }

    /**
     * 恢复（BR-809）：下次到期日重新对齐到"今天之后的第一期"，<b>不补发暂停期间的历史草稿</b>。
     *
     * <p>否则暂停半年再恢复，会一次性冒出 6 笔早已付过的房租草稿。
     */
    public void resume(AccessContext actor, long ruleId) {
        RecurringRule existing = requireRule(ruleId);
        if (!existing.isPaused()) {
            throw new BusinessException(String.format("「%s」不是暂停状态，无需恢复。", existing.name()));
        }
        LocalDate today = LocalDate.now(clock);
        LocalDate nextDue = existing.occurrenceAt(existing.indexAtOrAfter(today));
        if (existing.endDate() != null && nextDue.isAfter(existing.endDate())) {
            // 暂停期间已经越过结束日期：直接结束，而不是恢复出一条永远不生成的规则
            transactions.inTransaction(() -> {
                rules.updateStatus(ruleId, RecurringStatus.ENDED);
                audit.success(actor, AuditAction.RECURRING_STATUS_CHANGE,
                        AuditLog.TargetType.RECURRING_RULE, ruleId,
                        Map.of("status", RecurringStatus.PAUSED.dbValue()),
                        Map.of("status", RecurringStatus.ENDED.dbValue(),
                                "reason", "结束日期已过"));
                return null;
            });
            throw new BusinessException(String.format("「%s」的结束日期已过，已自动结束。",
                    existing.name()), "如果还要继续这笔固定账单，请新建一条规则。");
        }
        transactions.inTransaction(() -> {
            rules.update(existing.withNextDueDate(nextDue).withStatus(RecurringStatus.ACTIVE));
            audit.success(actor, AuditAction.RECURRING_STATUS_CHANGE, AuditLog.TargetType.RECURRING_RULE,
                    ruleId, Map.of("status", RecurringStatus.PAUSED.dbValue()),
                    Map.of("status", RecurringStatus.ACTIVE.dbValue(),
                            "nextDueDate", nextDue.toString(),
                            "note", "恢复后从下一期继续，不补发暂停期间的草稿"));
            return null;
        });
        log.info("已恢复固定账单 {}，下次到期日 {}", ruleId, nextDue);
    }

    /** 手动结束（后续不再生成草稿；已生成的草稿与账单全部保留）。 */
    public void end(AccessContext actor, long ruleId) {
        RecurringRule existing = requireRule(ruleId);
        if (existing.isEnded()) {
            throw new BusinessException(String.format("「%s」已经结束了。", existing.name()));
        }
        changeStatus(actor, existing, RecurringStatus.ENDED);
    }

    /**
     * 删除规则（BR-814）。
     *
     * <p>只要这条规则产生过任何草稿（包括已入账的），就不能删除——数据库的外键是 RESTRICT，
     * 这是刻意的：草稿与账单都是"发生过的事"的痕迹，不该跟着规则一起消失。
     * 因此这里的做法是<b>明确拒绝并给出去路</b>（改为结束），而不是先删子记录再删父记录。
     */
    public void deleteRule(AccessContext actor, long ruleId) {
        RecurringRule existing = requireRule(ruleId);
        long drafts = occurrences.countByRule(ruleId);
        if (drafts > 0) {
            throw new BusinessException(
                    String.format("「%s」已经产生过 %d 条待确认 / 已入账记录，不能删除。", existing.name(), drafts),
                    "请改为「结束」——结束之后不再生成新草稿，历史记录与账单全部保留。");
        }
        transactions.inTransaction(() -> {
            rules.deleteById(ruleId);
            audit.success(actor, AuditAction.RECURRING_DELETE, AuditLog.TargetType.RECURRING_RULE, ruleId,
                    Map.of("name", existing.name(), "amountMinor", existing.amount().toMinor()),
                    Map.of("deleted", true));
            return null;
        });
        log.info("已删除固定账单规则 {}", ruleId);
    }

    private void changeStatus(AccessContext actor, RecurringRule rule, RecurringStatus status) {
        transactions.inTransaction(() -> {
            rules.updateStatus(rule.id(), status);
            audit.success(actor, AuditAction.RECURRING_STATUS_CHANGE, AuditLog.TargetType.RECURRING_RULE,
                    rule.id(), Map.of("status", rule.status().dbValue()),
                    Map.of("status", status.dbValue()));
            return null;
        });
        log.info("固定账单 {} 状态改为 {}", rule.id(), status.label());
    }

    // =====================================================================
    // 到期生成（BR-802 / 803 / 810 / 813）
    // =====================================================================

    /** 一轮生成的结果。 */
    public record GenerationResult(int created, int existing, List<String> notices) {

        /** 是否有新草稿产生（界面据此决定要不要提示）。 */
        public boolean hasNewDrafts() {
            return created > 0;
        }

        public String describe() {
            if (created == 0 && existing == 0) {
                return "没有到期的固定账单";
            }
            StringBuilder text = new StringBuilder();
            if (created > 0) {
                text.append(String.format("已生成 %d 条待确认账单", created));
            }
            if (existing > 0) {
                text.append(text.isEmpty() ? "" : "，")
                        .append(String.format("%d 条已存在（未重复生成）", existing));
            }
            if (!notices.isEmpty()) {
                text.append("。").append(String.join("；", notices));
            }
            return text.toString();
        }
    }

    /**
     * 生成到期的待确认草稿。
     *
     * <p>可以随便重复调用：同一期只会存在一条草稿（BR-803）。启动时、进入待确认页时、
     * 用户点「刷新」时都调它，不需要担心产生重复数据。
     *
     * <p>每条规则<b>各自一个事务</b>：某条规则的周期配置有异常时，其余规则的生成结果不受影响，
     * 用户也不会因为一条坏规则而拿不到任何草稿。
     */
    public GenerationResult generateDue(AccessContext actor, LocalDate today) {
        int maxPerRun = Math.max(1, settings.getInt(KEY_GENERATE_MAX, DEFAULT_GENERATE_MAX));
        List<RecurringRule> candidates = rules.findGeneratable(today);
        int created = 0;
        int existing = 0;
        List<String> notices = new ArrayList<>();

        for (RecurringRule rule : candidates) {
            int dueCount = rule.countDueUntil(today);
            List<LocalDate> dates = rule.dueDatesUntil(today, maxPerRun);
            if (dates.isEmpty()) {
                // 到期日已越过结束日期：规则自然结束（BR-813）
                if (rule.hasNoFurtherDueDates()) {
                    changeStatus(actor, rule, RecurringStatus.ENDED);
                }
                continue;
            }
            LocalDate lastDue = dates.get(dates.size() - 1);
            LocalDate nextDue = rule.nextDueAfter(lastDue);
            boolean finished = rule.endDate() != null && nextDue.isAfter(rule.endDate());

            int[] counters = transactions.inTransaction(() -> {
                int inserted = 0;
                int skipped = 0;
                for (LocalDate date : dates) {
                    if (occurrences.insertIfAbsent(
                            RecurringOccurrence.pending(rule.id(), date, rule.amount()))) {
                        inserted++;
                    } else {
                        skipped++;
                    }
                }
                if (finished) {
                    rules.updateStatus(rule.id(), RecurringStatus.ENDED);
                }
                rules.updateNextDueDate(rule.id(), nextDue);
                audit.success(actor, AuditAction.RECURRING_GENERATE, AuditLog.TargetType.RECURRING_RULE,
                        rule.id(),
                        Map.of("nextDueDate", rule.nextDueDate().toString()),
                        Map.of("generated", inserted, "skipped", skipped,
                                "nextDueDate", nextDue.toString(),
                                "status", finished ? RecurringStatus.ENDED.dbValue()
                                        : RecurringStatus.ACTIVE.dbValue()));
                return new int[] {inserted, skipped};
            });
            created += counters[0];
            existing += counters[1];
            int remaining = dueCount - dates.size();
            if (remaining > 0) {
                notices.add(String.format("「%s」还有 %d 期未生成，请稍后再刷新（每次最多生成 %d 期）",
                        rule.name(), remaining, maxPerRun));
            }
        }
        if (created > 0 || existing > 0) {
            log.info("固定账单到期生成：新增 {} 条、已存在 {} 条", created, existing);
        }
        return new GenerationResult(created, existing, notices);
    }

    // =====================================================================
    // 待确认账单的处理（BR-804 ~ BR-806）
    // =====================================================================

    /** 一条待确认草稿 + 其规则的展示信息（P-17 每一行）。 */
    public record PendingRow(RecurringOccurrence occurrence, RecurringRule rule, String accountName,
                             String categoryPath, String memberName) {

        /** 逾期天数（今天之前到期且未处理）。 */
        public long overdueDays(LocalDate today) {
            return occurrence.overdueDays(today);
        }

        public String describe() {
            return String.format("%s %s（%s）", Formatters.toDisplay(occurrence.dueDate().atStartOfDay()),
                    occurrence.amount().format(), rule.name());
        }
    }

    /** 待确认草稿列表（按到期日排序；先到期的先处理）。 */
    public List<PendingRow> listPending() {
        List<RecurringOccurrence> pending = occurrences.findPending();
        if (pending.isEmpty()) {
            return List.of();
        }
        Map<Long, RecurringRule> ruleById = new LinkedHashMap<>();
        for (RecurringRule rule : rules.findAll()) {
            ruleById.put(rule.id(), rule);
        }
        Map<Long, String> accountNames = new LinkedHashMap<>();
        for (Account account : accounts.findAll()) {
            accountNames.put(account.id(), account.name());
        }
        Map<Long, String> memberNames = new LinkedHashMap<>();
        members.findAll().forEach(member -> memberNames.put(member.id(), member.name()));
        Map<Long, String> categoryPaths = new LinkedHashMap<>();
        Map<Long, Category> categoryById = new LinkedHashMap<>();
        categories.findAll().forEach(category -> categoryById.put(category.id(), category));

        List<PendingRow> rows = new ArrayList<>();
        for (RecurringOccurrence occurrence : pending) {
            RecurringRule rule = ruleById.get(occurrence.ruleId());
            if (rule == null) {
                continue;
            }
            rows.add(new PendingRow(occurrence, rule, accountNames.getOrDefault(rule.accountId(), "—"),
                    categoryPath(rule, categoryById),
                    rule.memberId() == null ? "" : memberNames.getOrDefault(rule.memberId(), "")));
        }
        return rows;
    }

    /**
     * 确认入账（BR-805）。
     *
     * <p>草稿状态更新与账单生成在<b>同一个事务</b>里：要么两件事都成，要么都不成。
     * 不会出现"账单记了、草稿还挂在待确认列表上"（那会让用户重复入账），
     * 也不会出现"草稿标记已入账、账单却没写"（钱凭空消失）。
     *
     * @param command 确认时的实际内容（金额与时间可改，草稿只是预填值）
     * @return 生成的账单 id
     */
    public long confirm(AccessContext actor, long occurrenceId, TransactionCommand command) {
        RecurringOccurrence occurrence = requireOccurrence(occurrenceId);
        if (!occurrence.isPending()) {
            throw new BusinessException(
                    String.format("这条待确认账单已经处理过了（%s）。", occurrence.status().label()),
                    "请刷新列表查看最新状态。");
        }
        LocalDateTime handledAt = now();
        long txnId = transactions.inTransaction(() -> {
            long id = transactionService.createFromRecurring(actor, command,
                    TransactionService.recurringToken(occurrenceId));
            if (!occurrences.markConfirmed(occurrenceId, id, handledAt)) {
                throw new BusinessException("这条待确认账单已被处理，本次没有重复入账。",
                        "请刷新列表查看最新状态。");
            }
            audit.success(actor, AuditAction.RECURRING_CONFIRM,
                    AuditLog.TargetType.RECURRING_OCCURRENCE, occurrenceId,
                    Map.of("status", OccurrenceStatus.PENDING.dbValue(),
                            "dueDate", occurrence.dueDate().toString(),
                            "draftAmountMinor", occurrence.amount().toMinor()),
                    Map.of("status", OccurrenceStatus.CONFIRMED.dbValue(), "txnId", id,
                            "amountMinor", command.amount().toMinor()));
            return id;
        });
        log.info("待确认账单 {} 已入账为账单 {}", occurrenceId, txnId);
        return txnId;
    }

    /** 跳过本次（BR-806）：必须填原因，草稿保留为痕迹，不产生账单。 */
    public void skip(AccessContext actor, long occurrenceId, String reason) {
        ValidationResult validation = new ValidationResult();
        if (reason == null || reason.isBlank()) {
            validation.reject("skipReason", "请填写跳过原因（例如：本月免租、已用其他方式记账）");
        } else if (reason.strip().length() > Validators.MAX_REMARK_LENGTH) {
            validation.reject("skipReason", String.format("跳过原因最多 %d 个字",
                    Validators.MAX_REMARK_LENGTH));
        }
        validation.throwIfInvalid();

        RecurringOccurrence occurrence = requireOccurrence(occurrenceId);
        if (!occurrence.isPending()) {
            throw new BusinessException(
                    String.format("这条待确认账单已经处理过了（%s）。", occurrence.status().label()),
                    "请刷新列表查看最新状态。");
        }
        transactions.inTransaction(() -> {
            if (!occurrences.markSkipped(occurrenceId, reason.strip(), now())) {
                throw new BusinessException("这条待确认账单已被处理，本次没有重复处理。",
                        "请刷新列表查看最新状态。");
            }
            audit.success(actor, AuditAction.RECURRING_SKIP, AuditLog.TargetType.RECURRING_OCCURRENCE,
                    occurrenceId, Map.of("status", OccurrenceStatus.PENDING.dbValue()),
                    Map.of("status", OccurrenceStatus.SKIPPED.dbValue(), "reason", reason.strip()));
            return null;
        });
        log.info("待确认账单 {} 已跳过", occurrenceId);
    }

    /**
     * 清理过期草稿（把 {@code days} 天前仍未处理的草稿标记为已过期）。
     *
     * <p>只由用户显式点击触发，<b>绝不自动执行</b>：自动过期等于悄悄丢掉一条提醒。
     * 已过期的草稿不再出现在待确认列表里，但仍然留在数据库中（可在规则详情里看到）。
     */
    public int expireOldDrafts(AccessContext actor, int days) {
        int keepDays = Math.max(1, days);
        LocalDate before = LocalDate.now(clock).minusDays(keepDays);
        int expired = transactions.inTransaction(() -> {
            int count = occurrences.expirePendingBefore(before, now());
            if (count > 0) {
                audit.success(actor, AuditAction.RECURRING_EXPIRE, AuditLog.TargetType.RECURRING_OCCURRENCE,
                        null, Map.of("pendingBefore", before.toString()),
                        Map.of("expired", count));
            }
            return count;
        });
        log.info("已把 {} 之前未处理的 {} 条草稿标记为已过期", before, expired);
        return expired;
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).withNano(0);
    }

    // =====================================================================
    // 查询
    // =====================================================================

    public List<RecurringRule> listRules() {
        return rules.findAll();
    }

    public RecurringRule requireRule(long ruleId) {
        return rules.findById(ruleId)
                .orElseThrow(() -> new BusinessException("找不到这条固定账单，可能已被删除。", "请刷新列表后重试。"));
    }

    public RecurringOccurrence requireOccurrence(long occurrenceId) {
        return occurrences.findById(occurrenceId)
                .orElseThrow(() -> new BusinessException("找不到这条待确认账单，可能已被处理。",
                        "请刷新列表后重试。"));
    }

    /** 待确认草稿笔数（状态栏与总览的"本月 N 笔待确认账单"）。 */
    public long pendingCount() {
        return occurrences.countPending();
    }

    /** 某条规则的草稿（规则详情里看"处理过哪几期"）。 */
    public List<RecurringOccurrence> occurrencesOf(long ruleId) {
        return occurrences.findByRule(ruleId);
    }

    public long draftCount(long ruleId) {
        return occurrences.countByRule(ruleId);
    }

    /** 某账户被多少条规则引用（账户停用前的影响面提示）。 */
    public long ruleCountByAccount(long accountId) {
        return rules.countByAccount(accountId);
    }

    /** 某分类被多少条规则引用（分类停用前的影响面提示）。 */
    public long ruleCountByCategory(long categoryId) {
        return rules.countByCategory(categoryId);
    }

    /** 某账户被多少笔账单引用（与 {@code MemberService.referenceCount} 同样的用途）。 */
    public long txnCountByAccount(long accountId) {
        return txns.countByAccount(accountId);
    }

    /** 草稿数量上限的当前设置值（界面提示"每次最多生成 N 期"）。 */
    public int generateLimitPerRun() {
        return Math.max(1, settings.getInt(KEY_GENERATE_MAX, DEFAULT_GENERATE_MAX));
    }

    // =====================================================================
    // 内部
    // =====================================================================

    /**
     * 周期配置被改动后，新的"下次到期日"。
     *
     * <p>目标日期不早于今天就取今天之后的第一期；若原有进度还在未来，则保留原进度
     * （改个金额不该让已经排好的期次重新洗牌）。
     */
    private LocalDate nextDueFromNewSchedule(LocalDate startDate, LocalDate endDate,
                                             RecurrenceFrequency frequency, int intervalCount,
                                             RecurringRule existing) {
        RecurringRule probe = RecurringRule.create(existing.name(), existing.txnType(),
                existing.amount(), existing.accountId(), existing.categoryId(), existing.memberId(),
                frequency, intervalCount, startDate, endDate, existing.remark());
        if (endDate != null && endDate.isBefore(startDate)) {
            return startDate;
        }
        int index = probe.indexAtOrAfter(existing.nextDueDate());
        return probe.occurrenceAt(index);
    }

    private static String categoryPath(RecurringRule rule, Map<Long, Category> categoryById) {
        if (rule.categoryId() == null) {
            return "—";
        }
        Category category = categoryById.get(rule.categoryId());
        if (category == null) {
            return "（分类已不存在）";
        }
        if (category.parentId() == null) {
            return category.name();
        }
        Category parent = categoryById.get(category.parentId());
        return parent == null ? category.name() : parent.name() + " / " + category.name();
    }

    private void validateRule(String name, TxnType txnType, Money amount, long accountId,
                              Long categoryId, Long memberId, RecurrenceFrequency frequency,
                              int intervalCount, LocalDate startDate, LocalDate endDate,
                              String remark) {
        ValidationResult result = new ValidationResult();
        Validators.name(result, name, "名称", RecurringRule.MAX_NAME_LENGTH);
        Validators.amount(result, amount);
        Validators.remark(result, remark);
        if (txnType == null) {
            result.reject("type", "请选择类型（支出 / 收入）");
        } else if (txnType == TxnType.TRANSFER) {
            result.reject("type", "固定账单暂不支持转账");
        }
        if (frequency == null) {
            result.reject("frequency", "请选择重复频率");
        }
        if (intervalCount < 1 || intervalCount > RecurringRule.MAX_INTERVAL) {
            result.reject("interval", String.format("重复间隔应在 1 ~ %d 之间",
                    RecurringRule.MAX_INTERVAL));
        }
        if (startDate == null) {
            result.reject("startDate", "请选择开始日期");
        } else if (endDate != null && endDate.isBefore(startDate)) {
            result.reject("endDate", "结束日期不能早于开始日期");
        }

        accounts.findById(accountId).ifPresentOrElse(account -> {
            if (!account.isSelectable()) {
                result.reject("account", String.format("账户「%s」已停用，请重新选择", account.name()));
            }
        }, () -> result.reject("account", "该账户不存在，请重新选择"));

        // 分类的类型必须与规则类型**一致**，而且两种类型都必须有分类。
        //
        // 原实现无条件要求"分类必须是支出类型"，于是：
        //   · 收入型规则填收入分类 → 被拒（提示还是"不能用于支出账单"，驴唇不对马嘴）；
        //   · 收入型规则不填分类 → 通过（因为 else-if 只对 EXPENSE 报错）。
        // 但到期确认入账时，TransactionService 要求非转账账单必须有分类 →
        // "每月工资"这类收入型固定账单**永远无法确认入账**，且界面上没有补救入口。
        CategoryType expected = txnType == TxnType.INCOME ? CategoryType.INCOME : CategoryType.EXPENSE;
        if (categoryId == null) {
            result.reject("category", txnType == TxnType.INCOME
                    ? "收入类型的固定账单必须选择收入分类"
                    : "支出类型的固定账单必须选择分类");
        } else {
            Category category = categories.findById(categoryId).orElse(null);
            if (category == null) {
                result.reject("category", "该分类不存在，请重新选择");
            } else if (category.type() != expected) {
                result.reject("category", String.format("「%s」是%s分类，不能用于%s账单",
                        category.name(), category.type().label(),
                        txnType == TxnType.INCOME ? "收入" : "支出"));
            } else if (!category.isSelectable()) {
                result.reject("category", String.format("「%s」已停用，请重新选择分类", category.name()));
            }
        }

        if (memberId != null) {
            members.findById(memberId).ifPresent(member -> {
                if (!member.isSelectable()) {
                    result.reject("member", String.format("成员「%s」已停用，请重新选择", member.name()));
                }
            });
        }
        result.throwIfInvalid();
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }

    /** 某条规则的已入账笔数（删除保护提示里用）。 */
    public long confirmedCount(long ruleId) {
        return occurrences.countConfirmedByRule(ruleId);
    }

    /** 账单实体（供界面显示"已入账的账单"详情用）。 */
    public Txn requireTxn(long txnId) {
        return txns.findById(txnId)
                .orElseThrow(() -> new BusinessException("找不到这笔账单。", "请刷新后重试。"));
    }
}
