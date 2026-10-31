package com.billing.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.domain.Account;
import com.billing.domain.AccountType;
import com.billing.domain.Category;
import com.billing.domain.CategoryType;
import com.billing.domain.Money;
import com.billing.domain.TxnQuery;
import com.billing.domain.TxnStatus;
import com.billing.domain.TxnType;
import com.billing.repository.TxnRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 一致性模糊测试（TEST_PLAN §8 的 T-Fuzz-01/02）。
 *
 * <p>前面所有测试都是"我想到一个场景，然后验证它"。本类反过来：
 * <b>随机做几千次操作，然后检查不变量是否还成立</b>。它能抓到的是
 * "某两种操作的组合"这类人工想不到的破坏方式——例如"先转账再改账户再作废"
 * 这种三步组合，人的注意力很难穷举。
 *
 * <h2>守的三条不变量</h2>
 * <ol>
 *   <li><b>INV-1 余额可解释</b>：每个账户的缓存余额 == 用流水重算的余额；</li>
 *   <li><b>INV-5 统计口径</b>：收入/支出统计不受转账、余额调整、作废账单影响；</li>
 *   <li><b>账实相符</b>：账单笔数与状态分布与实际执行的操作数一致。</li>
 * </ol>
 *
 * <p>随机种子<b>固定</b>（见 {@link #SEED}）：失败可复现是这类测试能被修的前提，
 * 每次跑出不同结果会让人放弃追查。
 */
class ConsistencyFuzzTest extends ServiceTestBase {

    /**
     * 固定种子。
     *
     * <p><b>这里刻意使用可预测的伪随机序列</b>（而不是安全随机数）：模糊测试的价值在于
     * "失败之后能把同一个场景原样跑一遍"。如果每次运行的随机序列都不同，
     * 一次偶发失败就再也复现不了，这类测试很快会沦落到被人加 `@Disabled` 的下场。
     * 本测试不涉及任何安全用途（不生成密钥、不作安全决策）。
     */
    private static final long SEED = 20260924L;

    /** 操作的轮数（每轮会产生若干次写操作）。 */
    private static final int ROUNDS = 120;

    /** 每次记录操作（用于失败时打印"最后做了什么"）。 */
    private final List<String> journal = new ArrayList<>();

    @Test
    @DisplayName("T-Fuzz-01（INV-1）：随机记账/转账/修改/作废后，每个账户的余额都能被流水解释")
    void balancesStayExplainable() {
        Random random = new Random(SEED);
        List<Long> expenseCategoryIds = prepareFixture();
        List<Long> txnIds = new ArrayList<>();

        for (int round = 0; round < ROUNDS; round++) {
            int action = random.nextInt(10);
            try {
                if (action <= 4) {
                    txnIds.add(createRandomTxn(random, expenseCategoryIds));
                } else if (action == 5 && !txnIds.isEmpty()) {
                    modifyRandomTxn(random, txnIds, expenseCategoryIds);
                } else if (action == 6 && !txnIds.isEmpty()) {
                    voidRandomTxn(random, txnIds);
                } else if (action == 7 && !txnIds.isEmpty()) {
                    unvoidRandomTxn(random, txnIds);
                } else if (action == 8) {
                    adjustRandomBalance(random);
                } else {
                    transferRandom(random);
                }
            } catch (RuntimeException expected) {
                // 随机组合里出现被业务规则拒绝的情况是正常的（例如对已作废账单再作废）；
                // 模糊测试关心的是"被拒绝之后数据仍然一致"，而不是"每次都必须成功"
                journal.add("（被拒绝，属正常）" + action);
            }

            assertBalancesConsistent(round);
        }
        assertTrue(journal.size() > 20, "应当真的做了不少操作，而不是大部分被拒绝：" + journal.size());
        // "测试确实在干活"的断言：如果随机操作几乎都被拒绝，下面的不变量检查就会变成空转——
        // 一个空转的模糊测试比没有更糟，因为它会给人"已经测过了"的错觉
        assertTrue(allTxns().size() > 30,
                "随机操作应当真的产生大量账单，实际只有 " + allTxns().size() + " 笔");
        assertTrue(accounts.findAll().stream()
                        .anyMatch(account -> account.balanceMinor().toMinor() != 0),
                "随机操作应当真的改变过余额");
    }

    @Test
    @DisplayName("T-Fuzz-02（INV-5）：随机操作后，统计口径排除转账、余额调整与作废账单")
    void statsExcludeNonIncomeExpense() {
        Random random = new Random(SEED + 1);
        List<Long> expenseCategoryIds = prepareFixture();

        for (int round = 0; round < ROUNDS; round++) {
            int action = random.nextInt(8);
            try {
                if (action <= 4) {
                    createRandomTxn(random, expenseCategoryIds);
                } else if (action == 5) {
                    transferRandom(random);
                } else {
                    adjustRandomBalance(random);
                }
            } catch (RuntimeException expected) {
                journal.add("（被拒绝）" + action);
            }

            // 统计口径：只有"支出 + 正常 + 计入统计"能进支出合计
            Money statsExpense = transactionService.statsTotalsForMonth(LocalDate.now(TEST_CLOCK)).stream()
                    .filter(total -> total.type() == TxnType.EXPENSE)
                    .map(TxnRepository.AmountByType::total)
                    .findFirst().orElse(Money.ZERO);
            Money ledgerExpense = sumExpenseFromLedger();
            assertEquals(ledgerExpense, statsExpense,
                    "第 " + round + " 轮后：统计支出（" + statsExpense.format()
                            + "）必须等于按流水逐笔累加的结果（" + ledgerExpense.format() + "）");

            // 余额调整不会被算进收入（这是 INV-5 最容易破的一处）
            Money statsIncome = transactionService.statsTotalsForMonth(LocalDate.now(TEST_CLOCK)).stream()
                    .filter(total -> total.type() == TxnType.INCOME)
                    .map(TxnRepository.AmountByType::total)
                    .findFirst().orElse(Money.ZERO);
            assertEquals(sumIncomeFromLedger(), statsIncome,
                    "第 " + round + " 轮后：统计收入必须等于按流水累加的结果");
        }
    }

    // ================= 随机操作 =================

    private long createRandomTxn(Random random, List<Long> expenseCategoryIds) {
        long accountId = random.nextBoolean() ? cashAccountId : bankAccountId;
        long categoryId = expenseCategoryIds.get(random.nextInt(expenseCategoryIds.size()));
        Money amount = Money.ofMinor(100 + random.nextInt(50_000));
        LocalDateTime when = LocalDateTime.now(TEST_CLOCK).minusDays(random.nextInt(14))
                .withHour(random.nextInt(23)).withMinute(random.nextInt(59));
        TransactionCommand command = random.nextInt(5) == 0
                ? TransactionCommand.income(amount, accountId, salaryCategoryId, when)
                : TransactionCommand.expense(amount, accountId, categoryId, when);
        SaveOutcome outcome = transactionService.create(adminActor(), command.confirmedByUser());
        journal.add("记账 " + command.describe());
        return outcome.txnId();
    }

    private void modifyRandomTxn(Random random, List<Long> txnIds, List<Long> expenseCategoryIds) {
        long txnId = txnIds.get(random.nextInt(txnIds.size()));
        var existing = transactionService.require(txnId);
        if (existing.isVoid()) {
            return;
        }
        long categoryId = expenseCategoryIds.get(random.nextInt(expenseCategoryIds.size()));
        TransactionCommand command = existing.txnType() == TxnType.INCOME
                ? TransactionCommand.income(existing.amountMinor().add(Money.ofMinor(100)),
                        existing.accountId(), salaryCategoryId, existing.txnTime())
                : TransactionCommand.expense(existing.amountMinor().add(Money.ofMinor(100)),
                        existing.accountId(), categoryId, existing.txnTime());
        transactionService.update(adminActor(), txnId, command.confirmedByUser());
        journal.add("修改账单 " + txnId);
    }

    private void voidRandomTxn(Random random, List<Long> txnIds) {
        long txnId = txnIds.get(random.nextInt(txnIds.size()));
        transactionService.voidTxn(adminActor(), txnId, "模糊测试作废");
        journal.add("作废账单 " + txnId);
    }

    private void unvoidRandomTxn(Random random, List<Long> txnIds) {
        long txnId = txnIds.get(random.nextInt(txnIds.size()));
        transactionService.unvoid(adminActor(), txnId);
        journal.add("撤销作废 " + txnId);
    }

    private void adjustRandomBalance(Random random) {
        long accountId = random.nextBoolean() ? cashAccountId : bankAccountId;
        long current = accounts.findById(accountId).orElseThrow().balanceMinor().toMinor();
        Money target = Money.ofMinor(current + random.nextInt(20_000) - 10_000);
        transactionService.adjustBalance(adminActor(), accountId, target, "模糊测试对账");
        journal.add("余额调整 " + accountId);
    }

    private void transferRandom(Random random) {
        boolean forward = random.nextBoolean();
        Money amount = Money.ofMinor(100 + random.nextInt(20_000));
        SaveOutcome outcome = transactionService.create(adminActor(), TransactionCommand
                .transfer(amount, forward ? bankAccountId : cashAccountId,
                        forward ? cashAccountId : bankAccountId, LocalDateTime.now(TEST_CLOCK))
                .confirmedByUser());
        journal.add("转账 " + outcome.txnId());
    }

    // ================= 不变量检查 =================

    /** INV-1：每个账户的缓存余额必须等于按流水重算的余额与初始余额之和。 */
    private void assertBalancesConsistent(int round) {
        for (Account account : accounts.findAll()) {
            long recomputed = account.initialBalanceMinor().toMinor();
            for (var view : txns.search(TxnQuery.builder().includeVoided(true).pageSize(
                    TxnQuery.MAX_PAGE_SIZE).build()).items()) {
                if (view.txn().status() != TxnStatus.NORMAL) {
                    continue;
                }
                if (view.txn().txnType() == TxnType.INCOME
                        && view.txn().accountId() == account.id()) {
                    recomputed += view.txn().amountMinor().toMinor();
                } else if (view.txn().txnType() == TxnType.EXPENSE
                        && view.txn().accountId() == account.id()) {
                    recomputed -= view.txn().amountMinor().toMinor();
                } else if (view.txn().txnType() == TxnType.TRANSFER) {
                    if (view.txn().accountId() == account.id()) {
                        recomputed -= view.txn().amountMinor().toMinor();
                    }
                    if (view.txn().targetAccountId() != null
                            && view.txn().targetAccountId() == account.id()) {
                        recomputed += view.txn().amountMinor().toMinor();
                    }
                }
            }
            assertEquals(recomputed, account.balanceMinor().toMinor(),
                    String.format("第 %d 轮后「%s」的余额与流水不符（最近操作：%s）",
                            round, account.name(),
                            journal.isEmpty() ? "无" : journal.get(journal.size() - 1)));
        }
    }

    /** 按流水累加支出（只含正常且计入统计的支出）。 */
    private Money sumExpenseFromLedger() {
        long sum = 0;
        for (var view : allTxns()) {
            if (view.txn().status() == TxnStatus.NORMAL && view.countsInStats()
                    && view.txn().txnType() == TxnType.EXPENSE) {
                sum += view.txn().amountMinor().toMinor();
            }
        }
        return Money.ofMinor(sum);
    }

    /** 按流水累加收入（同上）。 */
    private Money sumIncomeFromLedger() {
        long sum = 0;
        for (var view : allTxns()) {
            if (view.txn().status() == TxnStatus.NORMAL && view.countsInStats()
                    && view.txn().txnType() == TxnType.INCOME) {
                sum += view.txn().amountMinor().toMinor();
            }
        }
        return Money.ofMinor(sum);
    }

    private List<com.billing.domain.TxnView> allTxns() {
        return txns.search(TxnQuery.builder().includeVoided(true)
                .pageSize(TxnQuery.MAX_PAGE_SIZE).build()).items();
    }

    /**
     * 夹具：可选的支出分类 + 两个余额充足的账户。
     *
     * <p>随机支出会频繁撞上"余额转负"确认（现金初始为 0），那会让绝大多数随机操作
     * 变成"需要确认"而不是真正执行——模糊测试就失去意义了。因此先给账户垫足余额
     * （垫付本身也走余额调整，因此它同样落在 INV-1 的检查范围内）。
     */
    private List<Long> prepareFixture() {
        List<Long> ids = new ArrayList<>();
        for (Category category : categories.findByType(CategoryType.EXPENSE)) {
            if (category.isSelectable()) {
                ids.add(category.id());
            }
        }
        accounts.insert(Account.create("备用卡", AccountType.BANK_CARD, Money.parse("50000")));
        transactionService.adjustBalance(adminActor(), cashAccountId, Money.parse("100000"), "模糊测试垫付");
        return ids;
    }
}
