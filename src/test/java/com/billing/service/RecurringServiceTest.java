package com.billing.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.domain.AuditAction;
import com.billing.domain.Money;
import com.billing.domain.OccurrenceStatus;
import com.billing.domain.RecurrenceFrequency;
import com.billing.domain.RecurringOccurrence;
import com.billing.domain.RecurringRule;
import com.billing.domain.RecurringStatus;
import com.billing.domain.TxnSource;
import com.billing.domain.TxnStatus;
import com.billing.domain.TxnType;
import com.billing.infra.BusinessException;
import com.billing.infra.ValidationException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 固定账单业务测试（TEST_PLAN §5.3 的 T-Rec-06、T-Rec-08 ~ T-Rec-14）。
 *
 * <p>这里守的核心是一条产品决策：<b>到期只生成草稿，绝不自动入账</b>（BR-802）。
 * 因此几乎每个用例都会先断言"生成之后余额没变、账单没多"，再去确认入账。
 * 如果哪天有人图省事把自动入账加回来，这些断言会立刻失败。
 */
class RecurringServiceTest extends ServiceTestBase {

    private static final LocalDate JANUARY_31 = LocalDate.of(2026, 1, 31);

    // ================= T-Rec-08：生成幂等 =================

    @Test
    @DisplayName("T-Rec-08（BR-803）：同一规则同一天重复生成，仍然只有一条草稿")
    void generationIsIdempotent() {
        long ruleId = monthlyRule(JANUARY_31, null);

        RecurringService.GenerationResult first = recurringService.generateDue(adminActor(), LocalDate.of(2026, 3, 31));
        assertEquals(3, first.created(), "1/31、2/28、3/31 三期");

        RecurringService.GenerationResult second = recurringService.generateDue(adminActor(), LocalDate.of(2026, 3, 31));
        assertEquals(0, second.created(), "重复执行不得产生新草稿");
        assertEquals(0, second.existing(), "已推进的规则不会重复看到同一期");

        // 即便把下次到期日人为拨回去（模拟"两个入口同时生成"），数据库的唯一索引也会拦住
        recurringRules.updateNextDueDate(ruleId, JANUARY_31);
        RecurringService.GenerationResult third = recurringService.generateDue(adminActor(), LocalDate.of(2026, 3, 31));
        assertEquals(0, third.created(), "同一期不可能生成第二条草稿");
        assertEquals(3, third.existing(), "三次都识别为已存在");

        assertEquals(3, recurringService.occurrencesOf(ruleId).size());
    }

    @Test
    @DisplayName("BR-802：生成草稿不产生账单、不动余额（这就是「绝不自动入账」）")
    void generationNeverTouchesMoney() {
        long cashBefore = balanceOf(cashAccountId);
        monthlyRule(JANUARY_31, null);

        recurgingGenerate(LocalDate.of(2026, 3, 31));

        assertEquals(cashBefore, balanceOf(cashAccountId), "生成草稿不能动余额");
        assertEquals(0, txns.count(com.billing.domain.TxnQuery.builder().includeVoided(true).build()),
                "生成草稿不能产生账单");
    }

    // ================= T-Rec-09 / T-Rec-10：确认入账 =================

    @Test
    @DisplayName("T-Rec-09（BR-804）：同一草稿确认两次只有一笔账单，第二次被拒绝")
    void confirmationHappensAtMostOnce() {
        long ruleId = monthlyRule(JANUARY_31, null);
        recurgingGenerate(LocalDate.of(2026, 3, 31));
        RecurringOccurrence draft = pendingOf(ruleId, LocalDate.of(2026, 1, 31));
        long cashBefore = balanceOf(cashAccountId);

        long txnId = recurringService.confirm(adminActor(), draft.id(), expenseCommand(draft.amount(),
                LocalDate.of(2026, 1, 31)));

        assertEquals(cashBefore - draft.amount().toMinor(), balanceOf(cashAccountId),
                "确认后余额必须扣减（阶段 10 验收标准：确认入账后余额正确）");
        assertEquals(TxnSource.RECURRING, transactionService.require(txnId).source());
        assertEquals(OccurrenceStatus.CONFIRMED,
                recurringService.requireOccurrence(draft.id()).status());
        assertEquals(txnId, recurringService.requireOccurrence(draft.id()).confirmedTxnId());

        BusinessException again = assertThrows(BusinessException.class, () -> recurringService
                .confirm(adminActor(), draft.id(), expenseCommand(draft.amount(), LocalDate.of(2026, 1, 31))));
        assertTrue(again.getMessage().contains("已经处理过"), again.getMessage());

        // 结构兜底：确定性令牌 + UNIQUE(submit_token)，即使绕过状态检查也只会得到同一笔账单
        long sameTxn = transactionService.createFromRecurring(adminActor(),
                expenseCommand(draft.amount(), LocalDate.of(2026, 1, 31)),
                TransactionService.recurringToken(draft.id()));
        assertEquals(txnId, sameTxn, "同一草稿的令牌必须指向同一笔账单");
        assertEquals(1, txns.count(com.billing.domain.TxnQuery.builder().includeVoided(true).build()));
    }

    @Test
    @DisplayName("T-Rec-10（BR-805）：确认时可以改金额，账单以修改后的值为准")
    void confirmWithModifiedAmount() {
        long ruleId = monthlyRule(JANUARY_31, null);
        recurgingGenerate(LocalDate.of(2026, 3, 31));
        RecurringOccurrence draft = pendingOf(ruleId, LocalDate.of(2026, 1, 31));
        long cashBefore = balanceOf(cashAccountId);

        long txnId = recurringService.confirm(adminActor(), draft.id(),
                expenseCommand(Money.parse("3180.50"), LocalDate.of(2026, 1, 31)));

        assertEquals(Money.parse("3180.50"), transactionService.require(txnId).amountMinor());
        assertEquals(cashBefore - Money.parse("3180.50").toMinor(), balanceOf(cashAccountId));
        assertEquals(draft.amount(), recurringService.requireOccurrence(draft.id()).amount(),
                "草稿金额是快照，不因确认时改动而被覆盖");
    }

    @Test
    @DisplayName("BR-812：改规则金额不影响已生成的草稿，只影响之后生成的期次")
    void draftAmountIsSnapshot() {
        long ruleId = monthlyRule(JANUARY_31, null);
        recurgingGenerate(LocalDate.of(2026, 1, 31));
        RecurringOccurrence january = pendingOf(ruleId, JANUARY_31);

        RecurringRule rule = recurringService.requireRule(ruleId);
        recurringService.updateRule(adminActor(), ruleId, rule.name(), rule.txnType(), Money.parse("3300"),
                rule.accountId(), rule.categoryId(), rule.memberId(), rule.frequency(),
                rule.intervalCount(), rule.startDate(), rule.endDate(), rule.remark());

        assertEquals(Money.parse("3000"), recurringService.requireOccurrence(january.id()).amount(),
                "已生成的草稿金额不变");
        recurgingGenerate(LocalDate.of(2026, 2, 28));
        assertEquals(Money.parse("3300"), pendingOf(ruleId, LocalDate.of(2026, 2, 28)).amount(),
                "之后生成的草稿用新金额");
    }

    // ================= T-Rec-11：跳过 =================

    @Test
    @DisplayName("T-Rec-11（BR-806）：跳过必须填原因，不产生账单，草稿保留痕迹")
    void skipRequiresReasonAndCreatesNoTxn() {
        long ruleId = monthlyRule(JANUARY_31, null);
        recurgingGenerate(LocalDate.of(2026, 3, 31));
        RecurringOccurrence draft = pendingOf(ruleId, JANUARY_31);

        assertThrows(ValidationException.class, () -> recurringService.skip(adminActor(), draft.id(), "  "));

        recurringService.skip(adminActor(), draft.id(), "本月免租");

        RecurringOccurrence skipped = recurringService.requireOccurrence(draft.id());
        assertEquals(OccurrenceStatus.SKIPPED, skipped.status());
        assertEquals("本月免租", skipped.skipReason());
        assertEquals(0, txns.count(com.billing.domain.TxnQuery.builder().includeVoided(true).build()));
        assertEquals(2, recurringService.pendingCount(), "其余两期仍在待确认");
    }

    // ================= T-Rec-06 / T-Rec-12：暂停与恢复 =================

    @Test
    @DisplayName("T-Rec-06（BR-809）：暂停期间不生成草稿；恢复后从下一期继续")
    void pausedRuleGeneratesNothing() {
        long ruleId = monthlyRule(JANUARY_31, null);

        recurringService.generateDue(adminActor(), LocalDate.of(2026, 1, 31));
        recurringService.pause(adminActor(), ruleId);

        RecurringService.GenerationResult whilePaused =
                recurringService.generateDue(adminActor(), LocalDate.of(2026, 6, 30));
        assertEquals(0, whilePaused.created(), "暂停期间不得生成任何草稿");
        assertEquals(1, recurringService.occurrencesOf(ruleId).size());

        recurringService.resume(adminActor(), ruleId);
        LocalDate nextDue = recurringService.requireRule(ruleId).nextDueDate();
        assertFalse(nextDue.isBefore(LocalDate.now(TEST_CLOCK)), "恢复后下次到期日必须落在今天之后");

        recurringService.generateDue(adminActor(), nextDue);
        assertEquals(2, recurringService.occurrencesOf(ruleId).size());
    }

    @Test
    @DisplayName("T-Rec-12（BR-809）：暂停 6 个月后恢复不会补发 6 条历史草稿")
    void resumeDoesNotBackfillHistory() {
        long ruleId = monthlyRule(LocalDate.now(TEST_CLOCK).minusMonths(6), null);
        recurringService.pause(adminActor(), ruleId);
        recurringService.resume(adminActor(), ruleId);

        RecurringService.GenerationResult result = recurringService.generateDue(adminActor(), LocalDate.now(TEST_CLOCK));
        assertTrue(result.created() <= 2,
                "恢复后最多生成当前这一期（可能因日期先后多一期），绝不能补 6 期：" + result.created());
    }

    @Test
    @DisplayName("BR-813：结束日期到达后规则自动结束，不再生成草稿")
    void ruleEndsWhenEndDatePasses() {
        long ruleId = monthlyRule(LocalDate.of(2026, 1, 31), LocalDate.of(2026, 2, 28));

        recurgingGenerate(LocalDate.of(2026, 6, 30));

        assertEquals(RecurringStatus.ENDED, recurringService.requireRule(ruleId).status());
        assertEquals(2, recurringService.occurrencesOf(ruleId).size(), "只应生成 1/31 与 2/28 两期");
        assertEquals(0, recurringService.generateDue(adminActor(), LocalDate.of(2026, 7, 31)).created());
    }

    // ================= T-Rec-13：单轮上限 =================

    @Test
    @DisplayName("T-Rec-13（BR-810）：单轮最多生成 12 条，并提示还有多少期未生成")
    void generationIsCappedPerRun() {
        long ruleId = recurringService.createRule(adminActor(), "每日通勤", TxnType.EXPENSE, Money.parse("10"),
                cashAccountId, waterCategoryId, null, RecurrenceFrequency.DAILY, 1,
                LocalDate.of(2026, 1, 1), null, null);

        RecurringService.GenerationResult result = recurringService.generateDue(adminActor(), LocalDate.of(2026, 6, 30));

        assertEquals(12, result.created(), "单轮上限 12 条");
        assertEquals(1, result.notices().size(), "必须提示还有多少期没生成");
        assertTrue(result.notices().get(0).contains("还有 169 期未生成"), result.notices().get(0));
        assertEquals(12, recurringService.draftCount(ruleId));

        // 下次再刷新会继续补，不会一次涌入
        RecurringService.GenerationResult more = recurringService.generateDue(adminActor(), LocalDate.of(2026, 6, 30));
        assertEquals(12, more.created());
    }

    // ================= T-Rec-14：删除保护 =================

    @Test
    @DisplayName("T-Rec-14（BR-814）：产生过草稿的规则不能删除，只能结束（草稿与账单全部留痕）")
    void rulesWithDraftsCannotBeDeleted() {
        long usedRule = monthlyRule(JANUARY_31, null);
        recurgingGenerate(LocalDate.of(2026, 1, 31));

        BusinessException refused = assertThrows(BusinessException.class,
                () -> recurringService.deleteRule(adminActor(), usedRule));
        assertTrue(refused.getMessage().contains("不能删除"), refused.getMessage());
        assertTrue(refused.suggestions().get(0).contains("结束"), refused.suggestions().toString());
        assertEquals(1, recurringRules.count(), "拒绝之后规则必须还在");

        recurringService.end(adminActor(), usedRule);
        assertEquals(RecurringStatus.ENDED, recurringService.requireRule(usedRule).status());
        assertEquals(1, recurringService.occurrencesOf(usedRule).size(), "结束不删除草稿");

        // 从未生成过任何草稿的规则（例如建错了）可以真正删除
        long unusedRule = monthlyRule(LocalDate.of(2027, 1, 31), null);
        recurringService.deleteRule(adminActor(), unusedRule);
        assertEquals(1, recurringRules.count());
    }

    // ================= 追加：过期清理与校验 =================

    @Test
    @DisplayName("清理过期草稿（用户主动）：只影响指定天数之前的待确认草稿，且不产生账单")
    void expireOldDrafts() {
        long ruleId = recurringService.createRule(adminActor(), "每日通勤", TxnType.EXPENSE, Money.parse("10"),
                cashAccountId, waterCategoryId, null, RecurrenceFrequency.DAILY, 1,
                LocalDate.now(TEST_CLOCK).minusDays(10), null, null);
        recurringService.generateDue(adminActor(), LocalDate.now(TEST_CLOCK));
        assertEquals(11, recurringService.pendingCount(), "10 天前到今天共 11 期");

        int expired = recurringService.expireOldDrafts(adminActor(), 5);

        assertEquals(5, expired, "只清理 5 天以前的那 5 期（-10 ~ -6 天），近 5 期仍然待确认");
        assertEquals(6, recurringService.pendingCount());
        assertEquals(5, recurringOccurrences.countByStatus(OccurrenceStatus.EXPIRED));
        assertEquals(0, txns.count(com.billing.domain.TxnQuery.builder().includeVoided(true).build()));
    }

    @Test
    @DisplayName("校验：支出必须选分类、间隔必须在 1~99、收入不需要分类")
    void ruleValidation() {
        ValidationException noCategory = assertThrows(ValidationException.class,
                () -> recurringService.createRule(adminActor(), "房租", TxnType.EXPENSE, Money.parse("3000"),
                        cashAccountId, null, null, RecurrenceFrequency.MONTHLY, 1,
                        LocalDate.of(2026, 1, 1), null, null));
        assertTrue(noCategory.getMessage().contains("必须选择分类"), noCategory.getMessage());

        assertThrows(ValidationException.class, () -> recurringService.createRule(adminActor(), "房租",
                TxnType.EXPENSE, Money.parse("3000"), cashAccountId, rentCategoryId, null,
                RecurrenceFrequency.MONTHLY, 0, LocalDate.of(2026, 1, 1), null, null));

        assertThrows(ValidationException.class, () -> recurringService.createRule(adminActor(), "工资",
                TxnType.EXPENSE, Money.parse("3000"), cashAccountId, salaryCategoryId, null,
                RecurrenceFrequency.MONTHLY, 1, LocalDate.of(2026, 1, 1), null, null));

        // 收入型规则**同样必须选收入分类**。
        //
        // 这里原来断言的是"收入不需要分类"（categoryId 为 null）——而那条断言刻画的正是缺陷本身：
        // 没有分类的收入型规则在到期确认入账时会被 TransactionService 拒绝
        // （非转账账单必须有分类），于是"每月工资"永远确认不了、界面上也没有补救入口。
        // 因此改成断言正确行为，并在下面用一条端到端用例证明这条路真的走通了。
        ValidationException incomeNoCategory = assertThrows(ValidationException.class,
                () -> recurringService.createRule(adminActor(), "月薪", TxnType.INCOME, Money.parse("20000"),
                        bankAccountId, null, null, RecurrenceFrequency.MONTHLY, 1,
                        LocalDate.of(2026, 1, 10), null, null));
        assertTrue(incomeNoCategory.getMessage().contains("必须选择收入分类"),
                incomeNoCategory.getMessage());

        // 收入规则填支出分类同样被拒（提示要说清是类型不匹配）
        ValidationException wrongType = assertThrows(ValidationException.class,
                () -> recurringService.createRule(adminActor(), "月薪", TxnType.INCOME, Money.parse("20000"),
                        bankAccountId, rentCategoryId, null, RecurrenceFrequency.MONTHLY, 1,
                        LocalDate.of(2026, 1, 10), null, null));
        assertTrue(wrongType.getMessage().contains("不能用于收入账单"), wrongType.getMessage());

        long salaryRule = recurringService.createRule(adminActor(), "月薪", TxnType.INCOME, Money.parse("20000"),
                bankAccountId, salaryCategoryId, null, RecurrenceFrequency.MONTHLY, 1,
                LocalDate.of(2026, 1, 10), null, null);
        assertEquals(salaryCategoryId, recurringService.requireRule(salaryRule).categoryId(),
                "收入型规则应当带上收入分类");

        // 结束日期早于开始日期
        assertThrows(ValidationException.class, () -> recurringService.createRule(adminActor(), "房租",
                TxnType.EXPENSE, Money.parse("3000"), cashAccountId, rentCategoryId, null,
                RecurrenceFrequency.MONTHLY, 1, LocalDate.of(2026, 3, 1),
                LocalDate.of(2026, 2, 1), null));
    }

    @Test
    @DisplayName("待确认列表带出规则信息，并按到期日排序")
    void pendingListCarriesRuleContext() {
        long ruleId = monthlyRule(JANUARY_31, null);
        recurgingGenerate(LocalDate.of(2026, 3, 31));

        List<RecurringService.PendingRow> rows = recurringService.listPending();

        assertEquals(3, rows.size());
        assertEquals(LocalDate.of(2026, 1, 31), rows.get(0).occurrence().dueDate(), "先到期的排在前面");
        assertEquals("房租", rows.get(0).rule().name());
        assertEquals("居住 / 房租", rows.get(0).categoryPath());
        assertEquals("现金", rows.get(0).accountName());
        assertEquals(ruleId, rows.get(0).rule().id());
    }

    @Test
    @DisplayName("生成与确认都留下审计：可以从日志回答「这笔房租是怎么来的」")
    void auditTrail() {
        long ruleId = monthlyRule(JANUARY_31, null);
        recurgingGenerate(LocalDate.of(2026, 1, 31));
        RecurringOccurrence draft = pendingOf(ruleId, JANUARY_31);
        recurringService.confirm(adminActor(), draft.id(), expenseCommand(draft.amount(), JANUARY_31));

        assertEquals(1, audit.query(null, null, AuditAction.RECURRING_CREATE, null, null, 1, 10)
                .totalCount());
        assertEquals(1, audit.query(null, null, AuditAction.RECURRING_GENERATE, null, null, 1, 10)
                .totalCount());
        assertEquals(1, audit.query(null, null, AuditAction.RECURRING_CONFIRM, null, null, 1, 10)
                .totalCount());
        assertEquals(1, audit.query(null, null, AuditAction.TXN_CREATE, null, null, 1, 10)
                .totalCount(), "确认入账同时是一笔账单的新增");
        assertTrue(audit.historyOf(com.billing.domain.AuditLog.TargetType.RECURRING_OCCURRENCE,
                draft.id()).get(0).afterJson().contains("CONFIRMED"));
    }

    // ================= 夹具 =================

    private long monthlyRule(LocalDate start, LocalDate end) {
        return recurringService.createRule(adminActor(), "房租", TxnType.EXPENSE, Money.parse("3000"),
                cashAccountId, rentCategoryId, meId, RecurrenceFrequency.MONTHLY, 1, start, end, null);
    }

    private void recurgingGenerate(LocalDate today) {
        recurringService.generateDue(adminActor(), today);
    }

    private RecurringOccurrence pendingOf(long ruleId, LocalDate dueDate) {
        return recurringService.occurrencesOf(ruleId).stream()
                .filter(occurrence -> occurrence.dueDate().equals(dueDate))
                .findFirst()
                .orElseThrow(() -> new AssertionError("找不到 " + dueDate + " 的草稿"));
    }

    private TransactionCommand expenseCommand(Money amount, LocalDate dueDate) {
        return TransactionCommand.expense(amount, cashAccountId, rentCategoryId,
                dueDate.atTime(9, 0)).withMember(meId).withRemark("房租").confirmedByUser();
    }

    private long balanceOf(long accountId) {
        return accounts.findById(accountId).orElseThrow().balanceMinor().toMinor();
    }

    @Test
    @DisplayName("收入型固定账单能真正确认入账（曾经是一条永远走不通的死路）")
    void incomeRecurringRuleCanActuallyBeConfirmed() {
        LocalDate today = LocalDate.of(2026, 9, 20);
        long ruleId = recurringService.createRule(adminActor(), "月薪", TxnType.INCOME, Money.parse("20000"),
                bankAccountId, salaryCategoryId, null, RecurrenceFrequency.MONTHLY, 1,
                today.minusMonths(1), null, null);

        recurringService.generateDue(adminActor(), today);
        RecurringOccurrence draft = pendingOf(ruleId, today.minusMonths(1));
        long bankBefore = balanceOf(bankAccountId);

        // 这条用例存在的意义就是这一句：它过去必定抛 ValidationException("请选择分类")
        long txnId = recurringService.confirm(adminActor(), draft.id(),
                com.billing.service.TransactionCommand
                        .income(Money.parse("20000"), bankAccountId, salaryCategoryId, today.atTime(9, 0))
                        .withRemark("月薪")
                        .confirmedByUser());

        assertTrue(txnId > 0, "确认后应当生成账单");
        assertEquals(bankBefore + 2_000_000L, balanceOf(bankAccountId),
                "确认收入型固定账单后账户余额应当增加");
        assertEquals(1, recurringService.confirmedCount(ruleId), "规则应记一次已确认");
    }
}
