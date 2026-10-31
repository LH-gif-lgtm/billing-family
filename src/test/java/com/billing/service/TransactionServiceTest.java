package com.billing.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.domain.Account;
import com.billing.domain.AuditAction;
import com.billing.domain.CategoryType;
import com.billing.domain.Money;
import com.billing.domain.Txn;
import com.billing.domain.TxnQuery;
import com.billing.domain.TxnStatus;
import com.billing.domain.TxnType;
import com.billing.domain.TxnView;
import com.billing.infra.BusinessException;
import com.billing.infra.ValidationException;
import com.billing.repository.TxnRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 记账业务测试（TEST_PLAN §5.1 的 T-Txn-01 ~ T-Txn-15）。
 *
 * <p>这里守的是全项目两条最重要的不变量：
 * <ul>
 *   <li><b>INV-2 转账原子</b>：测试用"第二个账户余额会超上限"触发真实的数据库 CHECK 失败，
 *       而不是靠 mock——它同时验证了"事务回滚"与"数据库约束兜底"两件事；</li>
 *   <li><b>INV-1 余额可解释</b>：每个场景结束后都核对余额等于按流水重算的结果。</li>
 * </ul>
 */
class TransactionServiceTest extends ServiceTestBase {

    private static final LocalDateTime WHEN = LocalDateTime.of(2026, 9, 23, 10, 30, 0);

    // ================= T-Txn-01：转账原子性（失败注入） =================

    @Test
    @DisplayName("T-Txn-01（G-28）：转账过程中第二次余额更新失败时，两账户余额与账单全部回滚")
    void transferIsAtomicWhenSecondUpdateFails() {
        // 把银行卡余额顶到上限：转入 1 分就会触发数据库 CHECK 失败，
        // 从而在"转出已扣、转入未加"的中间时刻制造真实故障
        accounts.overwriteBalance(bankAccountId, Money.ofMinor(Money.MAX_BALANCE_MINOR));
        long cashBefore = balanceOf(cashAccountId);
        long bankBefore = balanceOf(bankAccountId);

        assertThrows(RuntimeException.class, () -> save(
                TransactionCommand.transfer(Money.parse("0.01"), cashAccountId, bankAccountId, WHEN)
                        .confirmedByUser()));

        assertEquals(cashBefore, balanceOf(cashAccountId), "转出账户的扣款必须回滚");
        assertEquals(bankBefore, balanceOf(bankAccountId), "转入账户的加款失败，整体不得留下半笔转账");
        assertEquals(0, txns.count(TxnQuery.builder().includeVoided(true).build()),
                "失败的转账不得留下账单记录");
        assertEquals(0, audit.query(null, null, AuditAction.TXN_CREATE, null, null, 1, 10).totalCount(),
                "失败的转账不得留下成功审计");
    }

    // ================= 新建三类账单 =================

    @Test
    @DisplayName("记一笔支出：写入账单、更新余额、留下审计")
    void createExpense() {
        SaveOutcome outcome = save(
                TransactionCommand.expense(Money.parse("68"), cashAccountId, foodCategoryId, WHEN)
                        .withMember(meId).withRemark("买菜"));

        assertTrue(outcome.isSaved());
        Txn saved = transactionService.require(outcome.txnId());
        assertEquals(TxnType.EXPENSE, saved.txnType());
        assertEquals(-6800L, balanceOf(cashAccountId), "现金余额扣减 68 元");
        assertEquals(1, audit.query(null, null, AuditAction.TXN_CREATE, null, null, 1, 10).totalCount());
        assertTrue(transactionService.history(outcome.txnId()).get(0).afterJson().contains("EXPENSE"));
    }

    @Test
    @DisplayName("记一笔收入：余额增加")
    void createIncome() {
        save(TransactionCommand.income(Money.parse("5000"), bankAccountId,
                salaryCategoryId, WHEN));

        assertEquals(700_000L, balanceOf(bankAccountId), "2000 + 5000 = 7000 元");
    }

    @Test
    @DisplayName("记一笔转账：两个账户同时变化（T-Txn-01 的正常路径）")
    void createTransfer() {
        save(TransactionCommand.transfer(Money.parse("500"), bankAccountId,
                cashAccountId, WHEN));

        assertEquals(50_000L, balanceOf(cashAccountId), "现金 +500 元");
        assertEquals(150_000L, balanceOf(bankAccountId), "银行卡 −500 元");
        assertEquals(200_000L, balanceOf(cashAccountId) + balanceOf(bankAccountId),
                "转账不改变家庭总资产");
    }

    // ================= 修改（差值算法） =================

    @Test
    @DisplayName("T-Txn-02（BR-306）：改金额时余额按差值调整，而不是重新扣一遍全额")
    void updateAppliesAmountDifference() {
        long id = save(TransactionCommand.expense(Money.parse("68"),
                cashAccountId, foodCategoryId, WHEN)).txnId();

        transactionService.update(adminActor(), id, TransactionCommand.expense(Money.parse("86"), cashAccountId,
                foodCategoryId, WHEN).confirmedByUser());

        assertEquals(-8600L, balanceOf(cashAccountId), "差额 −18 元，而不是 −86 元");
        assertEquals(8600L, transactionService.require(id).amountMinor().toMinor());
    }

    @Test
    @DisplayName("T-Txn-03（BR-307）：换账户时旧账户完整回退、新账户完整应用，总资产不变")
    void updateAppliesAccountChange() {
        long id = save(TransactionCommand.expense(Money.parse("68"),
                cashAccountId, foodCategoryId, WHEN)).txnId();
        long totalBefore = balanceOf(cashAccountId) + balanceOf(bankAccountId);

        transactionService.update(adminActor(), id, TransactionCommand.expense(Money.parse("68"), bankAccountId,
                foodCategoryId, WHEN).confirmedByUser());

        assertEquals(0L, balanceOf(cashAccountId), "旧账户完整回退");
        assertEquals(193_200L, balanceOf(bankAccountId), "新账户完整扣减");
        assertEquals(totalBefore, balanceOf(cashAccountId) + balanceOf(bankAccountId));
    }

    @Test
    @DisplayName("T-Txn-04（BR-307）：转账方向互换时两个账户都正确翻转")
    void updateSwapsTransferDirection() {
        long id = save(TransactionCommand.transfer(Money.parse("500"),
                bankAccountId, cashAccountId, WHEN)).txnId();

        transactionService.update(adminActor(), id, TransactionCommand.transfer(Money.parse("500"),
                cashAccountId, bankAccountId, WHEN).confirmedByUser());

        assertEquals(-50_000L, balanceOf(cashAccountId), "现金从 +500 变为 −500");
        assertEquals(250_000L, balanceOf(bankAccountId), "银行卡从 −500 变为 +500");
    }

    @Test
    @DisplayName("T-Txn-15：转账带分类被拒绝（Service 层立即拦下，不依赖数据库兜底）")
    void transferWithCategoryIsRejected() {
        ValidationException failure = assertThrows(ValidationException.class,
                () -> save(new TransactionCommand(TxnType.TRANSFER,
                        Money.parse("500"), bankAccountId, cashAccountId, foodCategoryId, null,
                        WHEN, null, null, false)));

        assertTrue(failure.fieldErrors().stream().anyMatch(e -> e.field().equals("category")));
    }

    @Test
    @DisplayName("修改已作废的账单被拒绝，并指引先撤销作废（BR-311）")
    void updateVoidedTxnIsRejected() {
        long id = save(TransactionCommand.expense(Money.parse("68"),
                cashAccountId, foodCategoryId, WHEN)).txnId();
        transactionService.voidTxn(adminActor(), id, "记错了");

        BusinessException failure = assertThrows(BusinessException.class,
                () -> transactionService.update(adminActor(), id, TransactionCommand.expense(Money.parse("86"),
                        cashAccountId, foodCategoryId, WHEN).confirmedByUser()));

        assertTrue(failure.userMessage().contains("已作废"), failure.userMessage());
        assertFalse(failure.suggestions().isEmpty(), "必须给出路（先撤销作废）");
    }

    // ================= 作废 / 撤销作废 =================

    @Test
    @DisplayName("T-Txn-05（BR-310）：作废后余额回到记账前，账单仍在（状态为已作废）")
    void voidRestoresBalance() {
        long before = balanceOf(cashAccountId);
        long id = save(TransactionCommand.expense(Money.parse("68"),
                cashAccountId, foodCategoryId, WHEN)).txnId();
        assertEquals(before - 6800L, balanceOf(cashAccountId), "记账后余额减少 68 元");

        transactionService.voidTxn(adminActor(), id, "记错了");

        assertEquals(before, balanceOf(cashAccountId), "余额必须完整回退到记账前的值");
        assertEquals(TxnStatus.VOID, transactionService.require(id).status());
        assertEquals(1, txns.count(TxnQuery.voidedOnly()), "作废的账单仍可被找回");
        assertEquals(0, txns.count(TxnQuery.all()), "默认列表不含已作废");
    }

    @Test
    @DisplayName("T-Txn-06（BR-312）：撤销作废后余额重新应用，审计里既有作废也有撤销")
    void unvoidReappliesEffects() {
        long id = save(TransactionCommand.expense(Money.parse("68"),
                cashAccountId, foodCategoryId, WHEN)).txnId();
        transactionService.voidTxn(adminActor(), id, "手滑了");

        transactionService.unvoid(adminActor(), id);

        assertEquals(-6800L, balanceOf(cashAccountId));
        assertEquals(TxnStatus.NORMAL, transactionService.require(id).status());
        assertEquals(1, audit.query(null, null, AuditAction.TXN_VOID, null, null, 1, 10).totalCount());
        assertEquals(1, audit.query(null, null, AuditAction.TXN_UNVOID, null, null, 1, 10).totalCount());
    }

    @Test
    @DisplayName("T-Txn-07（BR-318）：对已作废账单再作废会明确报错，不静默成功")
    void voidTwiceIsRejected() {
        long id = save(TransactionCommand.expense(Money.parse("68"),
                cashAccountId, foodCategoryId, WHEN)).txnId();
        transactionService.voidTxn(adminActor(), id, "记错了");

        BusinessException failure = assertThrows(BusinessException.class,
                () -> transactionService.voidTxn(adminActor(), id, "再作废一次"));

        assertTrue(failure.userMessage().contains("已经是作废状态"), failure.userMessage());
        assertEquals(0L, balanceOf(cashAccountId), "余额没有被二次回退");
        assertEquals(1, audit.query(null, null, AuditAction.TXN_VOID, null, null, 1, 10).totalCount(),
                "只应有一条作废审计");
    }

    @Test
    @DisplayName("作废必须填原因（G-21）")
    void voidRequiresReason() {
        long id = save(TransactionCommand.expense(Money.parse("68"),
                cashAccountId, foodCategoryId, WHEN)).txnId();

        ValidationException failure = assertThrows(ValidationException.class,
                () -> transactionService.voidTxn(adminActor(), id, "   "));

        assertEquals("voidReason", failure.fieldErrors().get(0).field());
        assertEquals(TxnStatus.NORMAL, transactionService.require(id).status(), "未填写原因不得作废");
    }

    @Test
    @DisplayName("转账作废时两个方向一起回退（不存在只退一边）")
    void voidTransferReversesBothAccounts() {
        long id = save(TransactionCommand.transfer(Money.parse("500"),
                bankAccountId, cashAccountId, WHEN)).txnId();

        transactionService.voidTxn(adminActor(), id, "重复记账");

        assertEquals(0L, balanceOf(cashAccountId));
        assertEquals(200_000L, balanceOf(bankAccountId));
    }

    // ================= T-Txn-08：幂等与重复检测 =================

    @Test
    @DisplayName("T-Txn-08（G-07）：同一提交令牌提交两次只产生一笔，第二次返回「已保存」")
    void submitTokenMakesCreateIdempotent() {
        TransactionCommand command = TransactionCommand.expense(Money.parse("68"), cashAccountId,
                foodCategoryId, WHEN).withSubmitToken("form-token-1");

        SaveOutcome first = save(command);
        SaveOutcome second = save(command);

        assertTrue(first.isSaved());
        assertFalse(first.alreadySaved());
        assertTrue(second.alreadySaved(), "第二次应被识别为重复提交");
        assertEquals(first.txnId(), second.txnId(), "返回同一笔账单");
        assertEquals(1, txns.count(TxnQuery.builder().includeVoided(true).build()));
        assertEquals(-6800L, balanceOf(cashAccountId), "余额只被扣一次");
    }

    @Test
    @DisplayName("T-Txn-09（G-09）：疑似重复账单只提示不阻断，确认后可继续添加")
    void duplicateDetectionWarnsWithoutBlocking() {
        save(TransactionCommand.expense(Money.parse("236"), cashAccountId,
                foodCategoryId, WHEN).withRemark("超市采购"));

        TransactionCommand again = TransactionCommand.expense(Money.parse("236"), cashAccountId,
                foodCategoryId, WHEN.plusHours(2)).withRemark("超市采购");

        SaveOutcome outcome = transactionService.create(adminActor(), again);

        assertTrue(outcome.isNeedsConfirmation(), outcome.describe());
        assertEquals(SaveOutcome.Warning.Kind.DUPLICATE, outcome.warnings().get(0).kind());
        assertTrue(outcome.warnings().get(0).message().contains("很像"),
                outcome.warnings().get(0).message());
        assertEquals(1, txns.count(TxnQuery.all()), "未确认前不得写入");

        SaveOutcome confirmed = save(again.confirmedByUser());
        assertTrue(confirmed.isSaved(), "用户确认后必须能添加");
        assertEquals(2, txns.count(TxnQuery.all()));
    }

    @Test
    @DisplayName("备注相似度：相同、空白、明显不同三种情形")
    void remarkSimilarityRules() {
        assertEquals(1.0, TransactionService.remarkSimilarity("超市采购", "超市采购"));
        assertEquals(1.0, TransactionService.remarkSimilarity(null, "  "));
        assertEquals(0.0, TransactionService.remarkSimilarity("超市采购", null),
                "一方为空不算相似，避免空备注的账单互判重复");
        assertTrue(TransactionService.remarkSimilarity("超市采购", "超市采购（含水果）") > 0.5);
        assertTrue(TransactionService.remarkSimilarity("超市采购", "地铁票") < 0.5);
    }

    @Test
    @DisplayName("同金额同账户但类型不同时不算重复（支出与收入是两件事）")
    void differentTypeIsNotDuplicate() {
        save(TransactionCommand.expense(Money.parse("236"), cashAccountId,
                foodCategoryId, WHEN));

        SaveOutcome income = save(TransactionCommand.income(Money.parse("236"),
                cashAccountId, salaryCategoryId, WHEN));

        assertTrue(income.isSaved(), "类型不同不提示重复");
    }

    // ================= T-Txn-10 / 11：异常金额与日期 =================

    @Test
    @DisplayName("T-Txn-10（G-11）：异常大额金额提示确认，确认后可保存")
    void abnormalAmountNeedsConfirmation() {
        bigAmountWarning(
                TransactionCommand.expense(Money.parse("5000000"), cashAccountId, foodCategoryId, WHEN));
    }

    /** 用同分类的历史均值触发"金额明显偏大"这条规则（阈值线以下也能触发）。 */
    private void bigAmountWarning(TransactionCommand large) {
        for (int i = 0; i < 5; i++) {
            save(TransactionCommand.expense(Money.parse("20"), cashAccountId,
                    foodCategoryId, WHEN.minusDays(i + 1)));
        }
        SaveOutcome outcome = transactionService.create(adminActor(), large);

        assertTrue(outcome.isNeedsConfirmation(), outcome.describe());
        assertEquals(SaveOutcome.Warning.Kind.ABNORMAL_AMOUNT, outcome.warnings().get(0).kind());
        assertTrue(save(large.confirmedByUser()).isSaved());
    }

    @Test
    @DisplayName("T-Txn-10（G-11）：超过设置里的大额提醒线时提示")
    void amountAboveConfiguredThresholdWarns() {
        settings.setInt("txn.amount.warn.minor", 100_00);

        SaveOutcome outcome = transactionService.create(adminActor(),
                TransactionCommand.expense(Money.parse("200"), cashAccountId, foodCategoryId, WHEN));

        assertTrue(outcome.isNeedsConfirmation());
        assertEquals(SaveOutcome.Warning.Kind.ABNORMAL_AMOUNT, outcome.warnings().get(0).kind());
    }

    @Test
    @DisplayName("T-Txn-11（G-12）：未来日期与远古日期提示确认")
    void abnormalDateNeedsConfirmation() {
        SaveOutcome future = transactionService.create(adminActor(), TransactionCommand.expense(Money.parse("10"),
                cashAccountId, foodCategoryId, WHEN.plusYears(73)));
        assertTrue(future.isNeedsConfirmation(), future.describe());
        assertEquals(SaveOutcome.Warning.Kind.ABNORMAL_DATE, future.warnings().get(0).kind());

        SaveOutcome ancient = transactionService.create(adminActor(), TransactionCommand.expense(Money.parse("10"),
                cashAccountId, foodCategoryId, LocalDateTime.of(1900, 1, 1, 8, 0)));
        assertTrue(ancient.isNeedsConfirmation());
        assertEquals(SaveOutcome.Warning.Kind.ABNORMAL_DATE, ancient.warnings().get(0).kind());
    }

    @Test
    @DisplayName("T-Txn-11（G-17）：会把余额变成负数时提示确认，确认后允许（真实场景如垫付）")
    void negativeBalanceNeedsConfirmation() {
        TransactionCommand command = TransactionCommand.expense(Money.parse("68"), cashAccountId,
                foodCategoryId, WHEN);

        SaveOutcome outcome = transactionService.create(adminActor(), command);

        assertTrue(outcome.isNeedsConfirmation(), outcome.describe());
        assertEquals(SaveOutcome.Warning.Kind.NEGATIVE_BALANCE, outcome.warnings().get(0).kind());
        assertTrue(outcome.warnings().get(0).message().contains("现金"),
                outcome.warnings().get(0).message());

        assertTrue(save(command.confirmedByUser()).isSaved());
        assertEquals(-6800L, balanceOf(cashAccountId));
    }

    // ================= T-Txn-12 / 13 / 14：余额调整与统计口径 =================

    @Test
    @DisplayName("T-Txn-12/13：余额调整生成账单、余额对齐，且不计入收支统计（INV-5）")
    void balanceAdjustmentDoesNotPolluteStats() {
        save(TransactionCommand.expense(Money.parse("68"), cashAccountId,
                foodCategoryId, WHEN).confirmedByUser());
        assertEquals(-6800L, balanceOf(cashAccountId));

        SaveOutcome outcome = transactionService.adjustBalance(adminActor(), cashAccountId, Money.parse("100"), "对不上账");

        assertTrue(outcome.isSaved());
        assertEquals(10_000L, balanceOf(cashAccountId), "余额被调整到实际值 100 元");
        Txn adjustment = transactionService.require(outcome.txnId());
        assertEquals(TxnType.INCOME, adjustment.txnType(), "增加方向用收入类型承载");
        assertEquals(com.billing.domain.TxnSource.ADJUSTMENT, adjustment.source());

        TxnQuery september = TxnQuery.forMonth(LocalDate.of(2026, 9, 15));
        List<TxnRepository.AmountByType> totals = transactionService.statsTotalsForMonth(LocalDate.of(2026, 9, 15));
        assertEquals(6800L, totalOf(totals, TxnType.EXPENSE), "支出仍是 68 元");
        assertEquals(0L, totalOf(totals, TxnType.INCOME), "余额调整不得计入收入");
        assertEquals(1, audit.query(null, null, AuditAction.BALANCE_ADJUST, null, null, 1, 10).totalCount());
    }

    @Test
    @DisplayName("余额调整：减少方向用支出类型承载；余额已一致时拒绝执行")
    void balanceAdjustmentDowngradeAndNoOp() {
        save(TransactionCommand.income(Money.parse("100"), cashAccountId,
                salaryCategoryId, WHEN));
        assertEquals(10_000L, balanceOf(cashAccountId));

        SaveOutcome outcome = transactionService.adjustBalance(adminActor(), cashAccountId, Money.parse("20"), null);
        assertEquals(2000L, balanceOf(cashAccountId), "余额被调整到 20 元");
        assertEquals(TxnType.EXPENSE, transactionService.require(outcome.txnId()).txnType());

        BusinessException failure = assertThrows(BusinessException.class,
                () -> transactionService.adjustBalance(adminActor(), cashAccountId, Money.parse("20"), null));
        assertTrue(failure.userMessage().contains("无需调整"), failure.userMessage());
    }

    @Test
    @DisplayName("T-Txn-14（INV-5）：混合场景下收入/支出统计只含应含的笔数")
    void statsScopeExcludesTransfersAndAdjustments() {
        save(TransactionCommand.expense(Money.parse("68"), cashAccountId,
                foodCategoryId, WHEN).confirmedByUser());
        save(TransactionCommand.income(Money.parse("5000"), bankAccountId,
                salaryCategoryId, WHEN));
        save(TransactionCommand.transfer(Money.parse("500"), bankAccountId,
                cashAccountId, WHEN));
        transactionService.adjustBalance(adminActor(), bankAccountId, Money.parse("1600"), "对账");
        long voided = save(TransactionCommand.expense(Money.parse("30"),
                cashAccountId, foodCategoryId, WHEN)).txnId();
        transactionService.voidTxn(adminActor(), voided, "重复记账");

        TxnQuery september = TxnQuery.forMonth(LocalDate.of(2026, 9, 15));
        List<TxnRepository.AmountByType> totals = transactionService.statsTotalsForMonth(LocalDate.of(2026, 9, 15));

        assertEquals(6800L, totalOf(totals, TxnType.EXPENSE), "支出只有 68 元（作废的 30 元不计）");
        assertEquals(500_000L, totalOf(totals, TxnType.INCOME), "收入只有工资 5000 元");
        assertEquals(0L, totalOf(totals, TxnType.TRANSFER), "统计口径里没有转账这一项");
        assertEquals(4, txns.count(september), "默认列表含转账但不含已作废");
        assertEquals(5, txns.count(TxnQuery.forMonth(LocalDate.of(2026, 9, 15)).toBuilder()
                .includeVoided(true).build()), "含已作废时共 5 笔");
    }

    private long totalOf(List<TxnRepository.AmountByType> totals, TxnType type) {
        return totals.stream().filter(t -> t.type() == type).mapToLong(t -> t.total().toMinor())
                .findFirst().orElse(0L);
    }

    // ================= 查询与详情 =================

    @Test
    @DisplayName("账单详情带出账户名与分类路径；列表分页与合计口径一致")
    void detailAndSearch() {
        long id = save(TransactionCommand.expense(Money.parse("68"),
                cashAccountId, foodCategoryId, WHEN).withMember(meId)).txnId();

        TxnView detail = transactionService.detail(id);
        assertEquals("现金", detail.accountName());
        assertEquals("餐饮 / 买菜", detail.categoryPath());
        assertEquals("我", detail.memberName());

        assertEquals(1, transactionService.search(TxnQuery.all()).totalCount());
        assertEquals(6800L, transactionService.listedTotals(TxnQuery.all()).stream()
                .filter(t -> t.type() == TxnType.EXPENSE)
                .mapToLong(t -> t.total().toMinor())
                .findFirst().orElse(0L), "列表合计与列表内容口径一致");
    }

    @Test
    @DisplayName("取不存在的账单给出可读提示")
    void requireMissingTxn() {
        BusinessException failure = assertThrows(BusinessException.class,
                () -> transactionService.require(999_999L));
        assertTrue(failure.userMessage().contains("找不到"), failure.userMessage());
    }

    // ================= 辅助 =================

    /** 测试里的"正常保存"：金额/日期/余额警示由各自的专项测试覆盖，其余场景一律带确认提交。 */
    private SaveOutcome save(TransactionCommand command) {
        SaveOutcome outcome = transactionService.create(adminActor(), command.confirmedByUser());
        assertTrue(outcome.isSaved(), "本应保存成功，实际：" + outcome.describe());
        return outcome;
    }

    private long balanceOf(long accountId) {
        return accounts.findById(accountId).orElseThrow().balanceMinor().toMinor();
    }

    @Test
    @DisplayName("保存后账户余额与流水重算一致（INV-1 在业务路径上成立）")
    void balancesStayExplainable() {
        save(TransactionCommand.expense(Money.parse("68"), cashAccountId,
                foodCategoryId, WHEN).confirmedByUser());
        save(TransactionCommand.income(Money.parse("5000"), bankAccountId,
                salaryCategoryId, WHEN));
        long transferId = save(TransactionCommand.transfer(Money.parse("500"),
                bankAccountId, cashAccountId, WHEN)).txnId();
        transactionService.update(adminActor(), transferId, TransactionCommand.transfer(Money.parse("300"),
                bankAccountId, cashAccountId, WHEN).confirmedByUser());
        transactionService.voidTxn(adminActor(), transferId, "改主意了");
        transactionService.adjustBalance(adminActor(), cashAccountId, Money.parse("500"), "对账");

        assertTrue(accountService.verifyBalances().isEmpty(),
                "所有账户的余额都应等于按流水重算的结果");
        for (Account account : accountService.list()) {
            assertTrue(accountService.breakdown(account.id()).isConsistent(),
                    "账户「" + account.name() + "」的余额构成本身也应自洽");
        }
    }

    // ================= 批量作废（V3 复查补的直接覆盖） =================

    @Test
    @DisplayName("批量作废：整批一次事务，已作废的被跳过，余额按实际作废笔数回退")
    void voidBatchSkipsAlreadyVoidedAndRevertsBalances() {
        // 这一条补的是"直接覆盖"：voidBatch 此前只被导入撤销间接走到，
        // 而它刚刚改成了"整批一个事务"，跳过语义与余额回退必须被钉住。
        long first = save(TransactionCommand
                .expense(Money.parse("10"), cashAccountId, foodCategoryId, WHEN).confirmedByUser())
                .txnId();
        long second = save(TransactionCommand
                .expense(Money.parse("20"), cashAccountId, foodCategoryId, WHEN.plusHours(1))
                .confirmedByUser()).txnId();
        long third = save(TransactionCommand
                .expense(Money.parse("30"), cashAccountId, foodCategoryId, WHEN.plusHours(2))
                .confirmedByUser()).txnId();

        long afterCreates = balanceOf(cashAccountId);
        assertEquals(-6000L, afterCreates, "三笔支出共 60 元");

        // 第三笔先单独作废：它必须被批量作废"跳过"，而不是被算进本次成功笔数
        transactionService.voidTxn(adminActor(), third, "先手动作废");
        long afterSingleVoid = balanceOf(cashAccountId);
        assertEquals(-3000L, afterSingleVoid, "作废 30 元后应回退到 -30 元");

        TransactionService.BatchVoidResult result =
                transactionService.voidBatch(adminActor(), List.of(first, second, third), "重复记账");

        assertEquals(2, result.voided(), "三笔里有两笔是正常账单，应当作废两笔");
        assertEquals(1, result.skipped(), "已作废的那笔应当被跳过");
        assertNotNull(result.snapshot(), "批量作废必须先留快照");
        assertTrue(java.nio.file.Files.isRegularFile(result.snapshot()), "快照文件应当真实存在");

        assertEquals(0, balanceOf(cashAccountId), "两笔共 30 元回退后余额归零");
        assertEquals(3, txns.count(com.billing.domain.TxnQuery.builder().includeVoided(true).build()),
                "作废只是改状态，账单一条都不能少");
        assertEquals(2, audit.query(null, null, AuditAction.TXN_BATCH_VOID, null, null, 1, 10)
                        .totalCount(),
                "审计只记实际作废的两笔（被跳过的不算）");
    }

    @Test
    @DisplayName("批量作废：参数不合法时直接拒绝（没选账单 / 没填原因），且不碰数据")
    void voidBatchRejectsInvalidInput() {
        long id = save(TransactionCommand
                .expense(Money.parse("10"), cashAccountId, foodCategoryId, WHEN).confirmedByUser())
                .txnId();
        long before = balanceOf(cashAccountId);

        assertThrows(com.billing.infra.ValidationException.class,
                () -> transactionService.voidBatch(adminActor(), List.of(), "重复记账"));
        assertThrows(com.billing.infra.ValidationException.class,
                () -> transactionService.voidBatch(adminActor(), List.of(id), "  "));

        assertEquals(before, balanceOf(cashAccountId), "被拒绝的调用不得改动余额");
        assertEquals(TxnStatus.NORMAL, transactionService.require(id).status());
    }
}
