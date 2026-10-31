package com.billing.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.domain.Account;
import com.billing.domain.AccountType;
import com.billing.domain.AuditAction;
import com.billing.domain.BalanceBreakdown;
import com.billing.domain.CategoryType;
import com.billing.domain.LedgerEffects;
import com.billing.domain.Money;
import com.billing.domain.Txn;
import com.billing.domain.TxnQuery;
import com.billing.domain.TxnSource;
import com.billing.infra.AppException;
import com.billing.infra.BusinessException;
import com.billing.infra.ValidationException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 账户业务测试：字段校验、名称冲突、停用与删除保护、余额构成、以流水重算修复。
 */
class AccountServiceTest extends ServiceTestBase {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 9, 23, 10, 30, 0);

    @Test
    @DisplayName("新建账户：校验通过后写入，并留下审计")
    void createAccount() {
        long before = audit.count();

        long id = accountService.create(adminActor(), new AccountService.CreateCommand(
                "微信零钱", AccountType.WECHAT, Money.parse("123.45"), "日常小额"));

        Account created = accountService.require(id);
        assertEquals("微信零钱", created.name());
        assertEquals(12_345L, created.balanceMinor().toMinor());
        assertEquals(before + 1, audit.count());
        assertEquals(1, audit.query(null, null, AuditAction.ACCOUNT_CREATE, null, null, 1, 10)
                .totalCount());
    }

    @Test
    @DisplayName("新建账户：字段级校验一次报全（名称为空 + 备注超长 + 类型缺失）")
    void createAccountValidation() {
        ValidationException failure = assertThrows(ValidationException.class,
                () -> accountService.create(adminActor(), new AccountService.CreateCommand(
                        "  ", null, null, "备".repeat(201))));

        assertEquals(4, failure.fieldErrors().size(), "名称、类型、初始余额、备注各一处");
        assertTrue(failure.fieldErrors().stream().anyMatch(e -> e.field().equals("name")));
        assertTrue(failure.fieldErrors().stream().anyMatch(e -> e.field().equals("type")));
        assertTrue(failure.fieldErrors().stream().anyMatch(e -> e.field().equals("initialBalance")));
        assertTrue(failure.fieldErrors().stream().anyMatch(e -> e.field().equals("remark")));
    }

    @Test
    @DisplayName("同名启用账户被拒绝，且提示给出出路")
    void duplicateNameIsRejectedWithSuggestion() {
        BusinessException failure = assertThrows(BusinessException.class,
                () -> accountService.create(adminActor(), new AccountService.CreateCommand(
                        "银行卡", AccountType.BANK_CARD, Money.ZERO, null)));

        assertTrue(failure.userMessage().contains("银行卡"), failure.userMessage());
        assertFalse(failure.suggestions().isEmpty(), "必须给出路（换名或停用旧账户）");
    }

    @Test
    @DisplayName("最后一个启用账户不能停用（G-27）")
    void cannotDeactivateLastActiveAccount() {
        accountService.deactivate(adminActor(), bankAccountId);

        BusinessException failure = assertThrows(BusinessException.class,
                () -> accountService.deactivate(adminActor(), cashAccountId));

        assertTrue(failure.userMessage().contains("至少要保留一个启用中的账户"), failure.userMessage());
        assertTrue(accountService.require(cashAccountId).isActive());
    }

    @Test
    @DisplayName("停用后可以重新启用；同名冲突时给出明确提示")
    void activateAccountWithNameClash() {
        accountService.deactivate(adminActor(), bankAccountId);
        accountService.activate(adminActor(), bankAccountId);
        assertTrue(accountService.require(bankAccountId).isActive());

        accountService.deactivate(adminActor(), bankAccountId);
        accounts.insert(Account.create("银行卡", AccountType.OTHER, Money.ZERO));

        BusinessException failure = assertThrows(BusinessException.class,
                () -> accountService.activate(adminActor(), bankAccountId));
        assertTrue(failure.userMessage().contains("同名"), failure.userMessage());
    }

    @Test
    @DisplayName("空账户可以删除；有账单引用的账户只能停用（G-23）")
    void deleteOnlyWhenUnused() {
        long unused = accountService.create(adminActor(), new AccountService.CreateCommand(
                "备用现金", AccountType.CASH, Money.ZERO, null));
        insertExpense(Money.parse("68"), cashAccountId, foodCategoryId);

        assertEquals(1, txns.count(TxnQuery.builder().accountId(cashAccountId).build()));

        BusinessException failure = assertThrows(BusinessException.class,
                () -> accountService.deleteIfEmpty(adminActor(), cashAccountId));
        assertTrue(failure.userMessage().contains("已被 1 笔账单使用"), failure.userMessage());
        assertFalse(failure.suggestions().isEmpty(), "必须提示「改为停用」这条路");

        accountService.deleteIfEmpty(adminActor(), unused);
        assertTrue(accountService.list().stream().noneMatch(a -> a.name().equals("备用现金")));
    }

    @Test
    @DisplayName("余额不为 0 的账户不能删除（删除会丢失金额信息）")
    void deleteRejectedWhenBalanceNotZero() {
        BusinessException failure = assertThrows(BusinessException.class,
                () -> accountService.deleteIfEmpty(adminActor(), bankAccountId));

        assertTrue(failure.userMessage().contains("余额不为 0"), failure.userMessage());
    }

    @Test
    @DisplayName("T-Acc-05：余额构成六项之和等于余额（支出 + 收入 + 转账 + 余额调整混合）")
    void breakdownSumsToBalance() {
        long adjustmentIncome = categoryService
                .resolveByName("余额调整", CategoryType.INCOME).orElseThrow().id();
        insertExpense(Money.parse("68"), cashAccountId, foodCategoryId);
        insertIncome(Money.parse("5000"), bankAccountId, salaryCategoryId);
        insertTransfer(Money.parse("500"), bankAccountId, cashAccountId);
        insertWithEffects(Txn.income(Money.parse("68"), cashAccountId, adjustmentIncome, NOW)
                .withSource(TxnSource.ADJUSTMENT));

        BalanceBreakdown cash = accountService.breakdown(cashAccountId);
        BalanceBreakdown bank = accountService.breakdown(bankAccountId);

        assertTrue(cash.isConsistent(), "现金：六项之和应与余额一致，差异 " + cash.discrepancyMinor());
        assertTrue(bank.isConsistent(), "银行卡：六项之和应与余额一致，差异 " + bank.discrepancyMinor());

        assertEquals(0L, cash.initialMinor(), "现金初始余额 0");
        assertEquals(50_000L, cash.transferInMinor(), "现金转入 500 元");
        assertEquals(0L, cash.transferOutMinor(), "现金没有转出");
        assertEquals(6800L, cash.expenseMinor(), "现金支出 68 元");
        assertEquals(6800L, cash.adjustmentMinor(), "余额调整 +68 元单列");
        assertEquals(0L, cash.incomeMinor(), "余额调整不得被算成收入（INV-5）");

        assertEquals(200_000L, bank.initialMinor(), "银行卡初始 2000 元");
        assertEquals(500_000L, bank.incomeMinor(), "工资 5000 元");
        assertEquals(50_000L, bank.transferOutMinor(), "银行卡转出 500 元");
        assertEquals(650_000L, bank.cachedBalanceMinor());
    }

    @Test
    @DisplayName("G-18：以流水重算修复余额——只改缓存、生成快照、逐账户审计")
    void recalculateBalancesRepairsOnlyCache() throws IOException {
        insertExpense(Money.parse("68"), cashAccountId, foodCategoryId);
        accounts.overwriteBalance(cashAccountId, Money.parse("999"));

        List<com.billing.db.IntegrityChecker.BalanceDiscrepancy> before =
                accountService.verifyBalances();
        assertEquals(1, before.size());
        assertEquals(99_900L, before.get(0).cachedMinor());

        int repaired = accountService.recalculateBalances();

        assertEquals(1, repaired);
        assertTrue(accountService.verifyBalances().isEmpty(), "修复后不应再有差异");
        assertEquals(-6800L, accountService.require(cashAccountId).balanceMinor().toMinor());
        assertEquals(1, txns.count(TxnQuery.all()), "修复不得生成或删除任何账单");
        assertEquals(1, audit.query(null, null, AuditAction.BALANCE_RECALC, null, null, 1, 10)
                .totalCount(), "修复必须留痕");
        assertTrue(hasSnapshotWithPrefix("PRE_RECALC"), "修复前必须生成快照（G-18）");
    }

    @Test
    @DisplayName("余额一致时重算不做任何事（不生成多余快照）")
    void recalculateIsNoOpWhenConsistent() throws IOException {
        insertExpense(Money.parse("68"), cashAccountId, foodCategoryId);

        assertEquals(0, accountService.recalculateBalances());
        assertFalse(hasSnapshotWithPrefix("PRE_RECALC"), "没有必要就不该产生快照");
    }

    @Test
    @DisplayName("总资产只统计启用账户；余额调整差额按「实际 − 系统」计算")
    void totalAssetsAndAdjustmentDelta() {
        assertEquals(200_000L, accountService.totalAssets().toMinor());

        assertEquals(6800L, accountService
                .adjustmentDelta(cashAccountId, Money.parse("68")).toMinor(), "系统 0 → 实际 68 元");
        assertEquals(0L, accountService.adjustmentDelta(cashAccountId, Money.ZERO).toMinor());
    }

    @Test
    @DisplayName("取不存在的账户给出可读提示而不是空指针")
    void requireMissingAccountFails() {
        AppException failure = assertThrows(AppException.class, () -> accountService.require(999_999L));
        assertTrue(failure.userMessage().contains("找不到该账户"), failure.userMessage());
    }

    @Test
    @DisplayName("修改账户：正常改名留痕；改成已存在的名称被拒")
    void updateAccount() {
        accountService.update(adminActor(), new AccountService.UpdateCommand(bankAccountId, "招行卡",
                AccountType.BANK_CARD, 3, "工资卡"));

        Account updated = accountService.require(bankAccountId);
        assertEquals("招行卡", updated.name());
        assertEquals(3, updated.sortOrder());

        BusinessException failure = assertThrows(BusinessException.class,
                () -> accountService.update(adminActor(), new AccountService.UpdateCommand(bankAccountId, "现金",
                        AccountType.BANK_CARD, 3, null)));
        assertTrue(failure.userMessage().contains("现金"), failure.userMessage());
    }

    // ================= 辅助 =================

    private boolean hasSnapshotWithPrefix(String prefix) throws IOException {
        try (Stream<Path> files = Files.list(paths.backupDir())) {
            return files.anyMatch(path -> path.getFileName().toString().contains(prefix));
        }
    }

    private long insertExpense(Money amount, long accountId, long categoryId) {
        return insertWithEffects(Txn.expense(amount, accountId, categoryId, NOW));
    }

    private long insertIncome(Money amount, long accountId, long categoryId) {
        return insertWithEffects(Txn.income(amount, accountId, categoryId, NOW));
    }

    private long insertTransfer(Money amount, long from, long to) {
        return insertWithEffects(Txn.transfer(amount, from, to, NOW));
    }

    /** 写入账单并按 {@link LedgerEffects} 更新余额，使账本保持自洽。 */
    private long insertWithEffects(Txn txn) {
        long id = txns.insert(txn);
        Txn saved = txns.findById(id).orElseThrow();
        LedgerEffects.effects(saved).forEach(effect ->
                accounts.applyBalanceDelta(effect.accountId(), effect.deltaMinor()));
        return id;
    }
}
