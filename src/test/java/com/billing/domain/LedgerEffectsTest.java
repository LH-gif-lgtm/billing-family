package com.billing.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 余额效应推导测试（TEST_PLAN §3.2 的 T-Eff-01 ~ T-Eff-05）。
 *
 * <p>这是 INV-1（余额可解释）与 INV-2（转账原子）在代码层的落点。核心断言有三条：
 * <ol>
 *   <li>转账的两个方向由<b>同一个方法一次产出</b> —— 因此"半笔转账"无法被表达；</li>
 *   <li>转账效应总和恒为 0 —— 转账不改变家庭总资产；</li>
 *   <li>作废账单效应为空，且作废动作等于"取反原效应" —— 因此不可能出现"作废了但余额没回退"。</li>
 * </ol>
 */
class LedgerEffectsTest {

    private static final long CASH = 1L;
    private static final long BANK = 2L;
    private static final long FOOD = 15L;
    private static final long SALARY = 100L;
    private static final LocalDateTime WHEN = LocalDateTime.of(2026, 9, 23, 10, 30, 0);

    // ================= T-Eff-01 / 02：收入与支出 =================

    @Test
    @DisplayName("T-Eff-01：支出 → 账户减少")
    void expenseReducesAccount() {
        Txn expense = Txn.expense(Money.parse("68"), CASH, FOOD, WHEN);

        List<BalanceEffect> effects = LedgerEffects.effects(expense);

        assertEquals(List.of(new BalanceEffect(CASH, -6800L)), effects);
        assertEquals(-6800L, LedgerEffects.total(effects));
    }

    @Test
    @DisplayName("T-Eff-02：收入 → 账户增加")
    void incomeIncreasesAccount() {
        Txn income = Txn.income(Money.parse("5000"), BANK, SALARY, WHEN);

        List<BalanceEffect> effects = LedgerEffects.effects(income);

        assertEquals(List.of(new BalanceEffect(BANK, 500_000L)), effects);
        assertEquals(500_000L, LedgerEffects.total(effects));
    }

    // ================= T-Eff-03 / 05：转账 =================

    @Test
    @DisplayName("T-Eff-03：转账 → 转出减少 + 转入增加，两笔同时产出")
    void transferAffectsBothAccountsAtOnce() {
        Txn transfer = Txn.transfer(Money.parse("500"), BANK, CASH, WHEN);

        List<BalanceEffect> effects = LedgerEffects.effects(transfer);

        assertEquals(2, effects.size(), "一笔转账必须同时产出两个方向的影响");
        assertEquals(List.of(new BalanceEffect(BANK, -50_000L), new BalanceEffect(CASH, 50_000L)),
                effects);
    }

    @Test
    @DisplayName("T-Eff-05：任意金额的转账，效应总和恒为 0（不改变家庭总资产）")
    void transferEffectsAlwaysSumToZero() {
        for (String amount : new String[] {"0.01", "1", "68.5", "500", "12345.67", "9999999999.99"}) {
            List<BalanceEffect> effects =
                    LedgerEffects.effects(Txn.transfer(Money.parse(amount), CASH, BANK, WHEN));

            assertEquals(0L, LedgerEffects.total(effects), "转账不创造也不消灭资金：" + amount);
            assertEquals(2, LedgerEffects.affectedAccountIds(effects).size());
        }
    }

    @Test
    @DisplayName("T-Eff-03：非转账调用 requireTargetAccountId 立即报错，而不是返回 null 传到下游")
    void requireTargetAccountIdFailsFast() {
        Txn expense = Txn.expense(Money.parse("68"), CASH, FOOD, WHEN);

        DomainException failure = assertThrows(DomainException.class, expense::requireTargetAccountId);
        assertTrue(failure.userMessage().contains("转账"), failure.userMessage());
    }

    // ================= T-Eff-04：作废 =================

    @Test
    @DisplayName("T-Eff-04：已作废账单的效应为空（与从未记账等价）")
    void voidedTransactionHasNoEffect() {
        Txn expense = Txn.expense(Money.parse("68"), CASH, FOOD, WHEN);
        Txn voided = expense.voided("记错了", WHEN.plusHours(1));

        assertTrue(LedgerEffects.effects(voided).isEmpty());
        assertEquals(0L, LedgerEffects.total(LedgerEffects.effects(voided)));
    }

    @Test
    @DisplayName("T-Eff-04：作废 = 取反原效应；新建后作废的净效应为 0")
    void reversalCancelsOriginalEffect() {
        Txn expense = Txn.expense(Money.parse("68"), CASH, FOOD, WHEN);

        List<BalanceEffect> original = LedgerEffects.effects(expense);
        List<BalanceEffect> reversal = LedgerEffects.reversed(expense);

        assertEquals(List.of(new BalanceEffect(CASH, 6800L)), reversal);

        List<BalanceEffect> combined = new java.util.ArrayList<>(original);
        combined.addAll(reversal);
        assertEquals(0L, LedgerEffects.total(LedgerEffects.merge(combined)),
                "记账后作废必须回到原点");
    }

    @Test
    @DisplayName("T-Eff-04：转账作废时两个方向一起取反（不存在只退一边）")
    void transferReversalCoversBothAccounts() {
        Txn transfer = Txn.transfer(Money.parse("500"), BANK, CASH, WHEN);

        List<BalanceEffect> reversal = LedgerEffects.reversed(transfer);

        assertEquals(2, reversal.size());
        assertEquals(0L, LedgerEffects.total(reversal));
        assertEquals(List.of(new BalanceEffect(BANK, 50_000L), new BalanceEffect(CASH, -50_000L)),
                reversal);
    }

    // ================= 修改账单：差值算法（BR-306/307） =================

    @Test
    @DisplayName("BR-306：只改金额时，差值只体现差额（不是重新扣一遍全额）")
    void differenceForAmountChange() {
        Txn before = Txn.expense(Money.parse("68"), CASH, FOOD, WHEN);
        Txn after = before.withAmount(Money.parse("86"));

        List<BalanceEffect> difference = LedgerEffects.difference(before, after);

        assertEquals(List.of(new BalanceEffect(CASH, -1800L)), difference, "差额应为 -18 元");
    }

    @Test
    @DisplayName("BR-307：换账户时旧账户完整回退、新账户完整应用，总资产不变")
    void differenceForAccountChange() {
        Txn before = Txn.expense(Money.parse("68"), CASH, FOOD, WHEN);
        Txn after = before.withAccounts(BANK, null);

        List<BalanceEffect> difference = LedgerEffects.difference(before, after);

        assertEquals(2, difference.size());
        assertTrue(difference.contains(new BalanceEffect(CASH, 6800L)), "旧账户必须完整回退");
        assertTrue(difference.contains(new BalanceEffect(BANK, -6800L)), "新账户必须完整应用");
        assertEquals(0L, LedgerEffects.total(difference), "同额换账户不改变总资产");
    }

    @Test
    @DisplayName("BR-306：支出改成收入时，差额体现两倍的金额变化")
    void differenceForTypeChange() {
        Txn before = Txn.expense(Money.parse("100"), CASH, FOOD, WHEN);
        Txn after = before.withType(TxnType.INCOME).withCategory(SALARY);

        List<BalanceEffect> difference = LedgerEffects.difference(before, after);

        assertEquals(List.of(new BalanceEffect(CASH, 20_000L)), difference,
                "从 -100 元变成 +100 元，差额是 +200 元");
    }

    @Test
    @DisplayName("BR-307：双向转账互换方向时，两个账户的余额都正确翻转")
    void differenceForTransferDirectionSwap() {
        Txn before = Txn.transfer(Money.parse("500"), BANK, CASH, WHEN);
        Txn after = before.withAccounts(CASH, BANK);

        List<BalanceEffect> difference = LedgerEffects.difference(before, after);

        assertEquals(0L, LedgerEffects.total(difference));
        assertTrue(difference.contains(new BalanceEffect(BANK, 100_000L)),
                "银行卡从 -500 变成 +500，差额 +1000");
        assertTrue(difference.contains(new BalanceEffect(CASH, -100_000L)),
                "现金从 +500 变成 -500，差额 -1000");
    }

    @Test
    @DisplayName("BR-312：从作废状态恢复（撤销作废）时，差值等于重新应用完整效应")
    void differenceFromVoidedToNormal() {
        Txn normal = Txn.expense(Money.parse("68"), CASH, FOOD, WHEN);
        Txn voided = normal.voided("误操作", WHEN);

        List<BalanceEffect> difference = LedgerEffects.difference(voided, normal);

        assertEquals(List.of(new BalanceEffect(CASH, -6800L)), difference,
                "作废记录无效应，恢复时应完整应用");
    }

    @Test
    @DisplayName("BR-306：无实际变化时差值为空（避免产生 0 元的多余余额更新）")
    void differenceIsEmptyWhenNothingChanges() {
        Txn before = Txn.expense(Money.parse("68"), CASH, FOOD, WHEN);
        Txn after = before.withRemark("换个备注");

        assertTrue(LedgerEffects.difference(before, after).isEmpty());
    }

    // ================= 合并与符号 =================

    @Test
    @DisplayName("按账户合并效应；合并后不再保留 0 值项（顺序按账户首次出现）")
    void mergeCombinesSameAccount() {
        List<BalanceEffect> merged = LedgerEffects.merge(List.of(
                new BalanceEffect(CASH, 100L),
                new BalanceEffect(BANK, 50L),
                new BalanceEffect(CASH, -100L),
                new BalanceEffect(CASH, 30L)));

        assertEquals(List.of(new BalanceEffect(CASH, 30L), new BalanceEffect(BANK, 50L)), merged,
                "现金先出现，因此排在前面；+100 与 -100 抵消后与 +30 合并");
        assertEquals(80L, LedgerEffects.total(merged));
    }

    @Test
    @DisplayName("带符号金额与效应一致（同一个事实不出现两种算法）")
    void signedAmountMatchesEffects() {
        Txn income = Txn.income(Money.parse("5000"), BANK, SALARY, WHEN);
        Txn expense = Txn.expense(Money.parse("68"), CASH, FOOD, WHEN);
        Txn transfer = Txn.transfer(Money.parse("500"), BANK, CASH, WHEN);

        assertEquals(LedgerEffects.effects(income).get(0).deltaMinor(),
                income.signedAmountMinorFor(BANK));
        assertEquals(LedgerEffects.effects(expense).get(0).deltaMinor(),
                expense.signedAmountMinorFor(CASH));
        assertEquals(-50_000L, transfer.signedAmountMinorFor(BANK), "转出账户视角为负");
        assertEquals(50_000L, transfer.signedAmountMinorFor(CASH), "转入账户视角为正");
        assertEquals(0L, transfer.signedAmountMinorFor(999L), "无关账户无影响");
        assertEquals(0L, transfer.signedAmountMinor(), "转账不产生收支金额");
    }

    @Test
    @DisplayName("效应对象可读：便于日志与测试定位问题")
    void effectToStringIsReadable() {
        assertEquals("账户1 -6800 分", new BalanceEffect(1L, -6800L).toString());
        assertEquals("账户1 +500 分", new BalanceEffect(1L, 500L).toString());
    }
}
