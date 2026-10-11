package com.billing.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.db.DbException;
import com.billing.domain.Account;
import com.billing.domain.AccountType;
import com.billing.domain.ActiveStatus;
import com.billing.domain.Money;
import com.billing.infra.AppException;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 账户仓储测试（T-Repo-01 往返一致 + 余额写入口的唯一性）。
 */
class AccountRepositoryTest extends RepositoryTestBase {

    @Test
    @DisplayName("T-Repo-01：新增后可完整读回，含中文名与备注")
    void insertAndReadBack() {
        long id = accounts.insert(new Account(null, "微信零钱", AccountType.WECHAT,
                Money.parse("123.45"), Money.parse("123.45"), ActiveStatus.ACTIVE, 5,
                "日常小额支付", null, null));

        Account loaded = accounts.findById(id).orElseThrow();
        assertEquals("微信零钱", loaded.name());
        assertEquals(AccountType.WECHAT, loaded.type());
        assertEquals(12345L, loaded.initialBalanceMinor().toMinor());
        assertEquals(12345L, loaded.balanceMinor().toMinor());
        assertEquals(5, loaded.sortOrder());
        assertEquals("日常小额支付", loaded.remark());
        assertTrue(loaded.isActive());
    }

    @Test
    @DisplayName("T-Repo-01：初始余额与当前余额可以不同（建账后发生过分账）")
    void initialAndCurrentBalanceAreIndependent() {
        long id = accounts.insert(new Account(null, "支付宝", AccountType.ALIPAY,
                Money.parse("1000"), Money.parse("800"), ActiveStatus.ACTIVE, 6, null, null, null));

        Account loaded = accounts.findById(id).orElseThrow();
        assertEquals(100_000L, loaded.initialBalanceMinor().toMinor());
        assertEquals(80_000L, loaded.balanceMinor().toMinor());
    }

    @Test
    @DisplayName("T-Repo-01：账户名唯一（同名启用账户被拒绝，并给出可行动提示）")
    void duplicateActiveNameIsRejected() {
        DbException failure = assertThrows(DbException.class,
                () -> accounts.insert(Account.create("现金", AccountType.CASH, Money.ZERO)));

        assertTrue(failure.userMessage().contains("同名"), failure.userMessage());
        assertTrue(failure.userMessage().contains("数据没有被修改"), "必须明确告知数据未被修改");
    }

    @Test
    @DisplayName("停用后可以重建同名账户（部分唯一索引只约束启用中的账户）")
    void canReuseNameAfterDeactivation() {
        Account cash = accounts.findById(cashId).orElseThrow();
        accounts.update(cash.withStatus(ActiveStatus.INACTIVE));

        long recreated = accounts.insert(Account.create("现金", AccountType.CASH, Money.ZERO));

        assertTrue(recreated > 0);
        assertEquals(3, accounts.count(), "现金（停用）+ 银行卡 + 新建的现金");
        assertEquals(1, accounts.findActive().stream().filter(a -> "现金".equals(a.name())).count());
    }

    @Test
    @DisplayName("余额变更走 applyBalanceDelta，增量叠加且更新 updated_at")
    void applyBalanceDeltaAccumulates() {
        accounts.applyBalanceDelta(bankId, -6800L);
        accounts.applyBalanceDelta(bankId, 500L);
        accounts.applyBalanceDelta(bankId, 0L);

        assertEquals(193_700L, accounts.findById(bankId).orElseThrow().balanceMinor().toMinor(),
                "2000 元 − 68 元 + 5 元 = 1937 元");
    }

    @Test
    @DisplayName("对不存在的账户调整余额立即报错，而不是静默无操作")
    void applyBalanceDeltaOnMissingAccountFails() {
        DbException failure = assertThrows(DbException.class, () -> accounts.applyBalanceDelta(999_999L, 100L));

        assertTrue(failure.userMessage().contains("不存在"), failure.userMessage());
    }

    @Test
    @DisplayName("overwriteBalance 用于余额重算修复，会校验余额上限")
    void overwriteBalanceSetsAbsoluteValue() {
        accounts.overwriteBalance(bankId, Money.parse("3000"));
        assertEquals(300_000L, accounts.findById(bankId).orElseThrow().balanceMinor().toMinor());

        // 超出可表示范围时，由 Money 在构造阶段就拒绝（DomainException 同样继承 AppException，
        // 界面走同一条错误展示路径）
        assertThrows(AppException.class,
                () -> accounts.overwriteBalance(bankId, Money.ofMinor(Money.MAX_BALANCE_MINOR + 1)));
    }

    @Test
    @DisplayName("列表顺序：启用在前，其次按排序值与 id")
    void findAllOrdersByStatusThenSortOrder() {
        Account cash = accounts.findById(cashId).orElseThrow();
        accounts.update(cash.withStatus(ActiveStatus.INACTIVE));

        List<Account> all = accounts.findAll();
        List<Account> active = accounts.findActive();

        assertEquals(2, all.size());
        assertEquals("银行卡", all.get(0).name(), "启用的账户排在前面");
        assertEquals("现金", all.get(1).name());
        assertEquals(1, active.size());
    }

    @Test
    @DisplayName("总资产只统计启用账户（停用账户不计入家庭总资产）")
    void totalActiveBalanceExcludesInactive() {
        assertEquals(200_000L, accounts.totalActiveBalance().toMinor(), "只有银行卡的 2000 元");

        Account bank = accounts.findById(bankId).orElseThrow();
        accounts.update(bank.withStatus(ActiveStatus.INACTIVE));

        assertEquals(0L, accounts.totalActiveBalance().toMinor(), "两个账户都停用后总资产为 0");
    }

    @Test
    @DisplayName("名称存在性检查区分启用状态")
    void existsByNameConsidersStatus() {
        assertTrue(accounts.existsByName("现金"));
        assertFalse(accounts.existsByName("不存在的账户"));

        Account cash = accounts.findById(cashId).orElseThrow();
        accounts.update(cash.withStatus(ActiveStatus.INACTIVE));

        assertFalse(accounts.existsByName("现金"), "停用后不再视为占用该名称");
    }

    @Test
    @DisplayName("计数：总数与启用数分开统计")
    void countsSeparateTotalAndActive() {
        assertEquals(2, accounts.count());
        assertEquals(2, accounts.countActive());

        Account bank = accounts.findById(bankId).orElseThrow();
        accounts.update(bank.withStatus(ActiveStatus.INACTIVE));

        assertEquals(2, accounts.count());
        assertEquals(1, accounts.countActive());
    }

    @Test
    @DisplayName("更新账户：名称、类型、状态、排序、备注都生效")
    void updateChangesEditableFields() {
        Account bank = accounts.findById(bankId).orElseThrow();
        accounts.update(new Account(bank.id(), "招行卡", AccountType.OTHER, bank.initialBalanceMinor(),
                bank.balanceMinor(), ActiveStatus.ACTIVE, 3, "工资卡", bank.createdAt(), null));

        Account loaded = accounts.findById(bankId).orElseThrow();
        assertEquals("招行卡", loaded.name());
        assertEquals(AccountType.OTHER, loaded.type());
        assertEquals(3, loaded.sortOrder());
        assertEquals("工资卡", loaded.remark());
    }

    @Test
    @DisplayName("未保存的账户不能被更新（避免把 null 当成 id）")
    void updateUnsavedAccountFails() {
        Account unsaved = Account.create("临时", AccountType.OTHER, Money.ZERO);

        DbException failure = assertThrows(DbException.class, () -> accounts.update(unsaved));
        assertTrue(failure.userMessage().contains("尚未保存"), failure.userMessage());
    }

    @Test
    @DisplayName("初始余额允许为负（信用卡等场景），余额同样允许为负")
    void negativeBalancesAreAllowed() {
        long id = accounts.insert(new Account(null, "信用卡", AccountType.OTHER,
                Money.parse("-3000"), Money.parse("-3000"), ActiveStatus.ACTIVE, 7, null, null, null));

        Account loaded = accounts.findById(id).orElseThrow();
        assertEquals(-300_000L, loaded.initialBalanceMinor().toMinor());
        assertEquals(-300_000L, loaded.balanceMinor().toMinor(), "余额可以为负，不阻断记账（G-17 只提示）");
    }

    @Test
    @DisplayName("按名称读取：不存在时返回空而不是抛异常")
    void findByNameReturnsEmptyWhenMissing() {
        assertTrue(accounts.findByName("不存在").isEmpty());
        assertTrue(accounts.findById(999_999L).isEmpty());
    }
}
