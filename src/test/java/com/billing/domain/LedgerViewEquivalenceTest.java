package com.billing.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.db.Database;
import com.billing.db.DbException;
import com.billing.support.DbFixture;
import com.billing.support.TempDb;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * T-Eff-06：Java 侧 {@link LedgerEffects} 与数据库视图 {@code v_account_ledger_balance} 的语义等价性。
 *
 * <p><b>为什么必须有这个测试</b>：余额公式在两处存在——Java 的 {@link LedgerEffects#effects}（写入路径）
 * 与视图里的 CASE 分支（校验与读取路径）。两者一旦漂移，就会出现"记账时算对一个数、体检时算出另一个数"
 * 的局面，而且两边各自的单测都会通过。这里用同一批混合数据同时喂给两侧并逐账户比对，堵住这个缝隙。
 *
 * <p>数据特意混合了：支出、收入、转账、余额调整、以及一笔<b>已作废</b>的支出。
 */
class LedgerViewEquivalenceTest {

    private static final LocalDateTime WHEN = LocalDateTime.of(2026, 9, 23, 10, 30, 0);

    @TempDir
    Path temp;

    @Test
    @DisplayName("混合场景下，Java 效应累加结果与视图重算结果完全一致")
    void javaEffectsMatchDatabaseView() throws SQLException {
        try (Database database = TempDb.freshDatabase(temp)) {
            long cash = DbFixture.accountIdByName(database, "现金");
            long bank = DbFixture.insertAccount(database, "银行卡", "BANK_CARD", 200_000);
            Long food = DbFixture.categoryIdByNameAndType(database, "买菜", "EXPENSE");
            Long salary = DbFixture.categoryIdByNameAndType(database, "工资", "INCOME");
            long adjustmentIncome = adjustmentCategoryId(database, "INCOME");

            List<Txn> transactions = new ArrayList<>();
            transactions.add(Txn.expense(Money.parse("68"), cash, food, WHEN));
            transactions.add(Txn.income(Money.parse("5000"), bank, salary, WHEN));
            transactions.add(Txn.transfer(Money.parse("500"), bank, cash, WHEN));
            transactions.add(Txn.income(Money.parse("68"), cash, adjustmentIncome, WHEN)
                    .withSource(TxnSource.ADJUSTMENT));
            Txn toVoid = Txn.expense(Money.parse("30"), cash, food, WHEN);
            transactions.add(toVoid);

            // 写入账单：其中最后一笔随后作废（作废后它对余额与统计都不再有任何影响）
            for (Txn txn : transactions) {
                insertTxn(database, txn, false);
            }
            insertTxn(database, toVoid, true);

            // Java 侧：从初始余额出发，用 effects() 累加出每个账户应有的余额
            Map<Long, Long> expected = new LinkedHashMap<>();
            expected.put(cash, initialBalance(database, cash));
            expected.put(bank, initialBalance(database, bank));
            for (Txn txn : transactions) {
                for (BalanceEffect effect : LedgerEffects.effects(txn)) {
                    expected.merge(effect.accountId(), effect.deltaMinor(), Long::sum);
                }
            }
            // 已作废的那笔必须没有任何影响
            for (BalanceEffect effect : LedgerEffects.effects(toVoid.voided("测试作废", WHEN))) {
                expected.merge(effect.accountId(), effect.deltaMinor(), Long::sum);
            }

            // 把 Java 算出的余额写成缓存值，再交给数据库视图重算并比对
            for (Map.Entry<Long, Long> entry : expected.entrySet()) {
                DbFixture.setCachedBalance(database, entry.getKey(), entry.getValue());
            }

            for (Map.Entry<Long, Long> entry : expected.entrySet()) {
                long computed = computedBalance(database, entry.getKey());
                assertEquals(entry.getValue(), computed,
                        "账户 " + entry.getKey() + " 的视图重算结果必须与 Java 效应一致");
            }
            assertEquals(0, database.integrity().quickCheck().balanceIssues().size(),
                    "两侧一致时，体检不应报告任何余额差异");
        }
    }

    @Test
    @DisplayName("转账的双向影响在视图侧同样成立（转入、转出同时改变）")
    void viewReflectsBothSidesOfTransfer() throws SQLException {
        try (Database database = TempDb.freshDatabase(temp)) {
            long cash = DbFixture.accountIdByName(database, "现金");
            long bank = DbFixture.insertAccount(database, "银行卡", "BANK_CARD", 200_000);
            // 现金：初始 1000 元、当前 1500 元（等会儿由视图验证它确实等于"初始 + 转入"）
            DbFixture.setInitialBalance(database, cash, 100_000);
            DbFixture.setCachedBalance(database, cash, 150_000);
            DbFixture.setCachedBalance(database, bank, 150_000);
            insertTxn(database, Txn.transfer(Money.parse("500"), bank, cash, WHEN), false);

            assertEquals(150_000L, computedBalance(database, cash), "现金：初始 1000 + 转入 500");
            assertEquals(150_000L, computedBalance(database, bank), "银行卡：初始 2000 − 转出 500");
            assertTrue(database.integrity().quickCheck().isHealthy());
        }
    }

    // ---------------------------------------------------------------------
    // 测试内的数据库访问：SQL 一律为就地字面量 + 参数绑定
    // ---------------------------------------------------------------------

    private long adjustmentCategoryId(Database database, String txnType) throws SQLException {
        Long id = DbFixture.categoryIdByNameAndType(database, "余额调整", txnType);
        if (id == null) {
            throw new DbException("种子数据缺少「余额调整」分类，无法继续测试");
        }
        return id;
    }

    private void insertTxn(Database database, Txn txn, boolean asVoided) throws SQLException {
        String insertSql = "INSERT INTO txn(txn_type, amount_minor, account_id, target_account_id, category_id, txn_time, status, void_reason, voided_at, source, created_at, updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)";
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(insertSql)) {
            ps.setString(1, txn.txnType().dbValue());
            ps.setLong(2, txn.amountMinor().toMinor());
            ps.setLong(3, txn.accountId());
            if (txn.targetAccountId() == null) {
                ps.setNull(4, java.sql.Types.INTEGER);
            } else {
                ps.setLong(4, txn.targetAccountId());
            }
            if (txn.categoryId() == null) {
                ps.setNull(5, java.sql.Types.INTEGER);
            } else {
                ps.setLong(5, txn.categoryId());
            }
            ps.setString(6, com.billing.infra.Formatters.toDb(txn.txnTime()));
            ps.setString(7, asVoided ? TxnStatus.VOID.dbValue() : TxnStatus.NORMAL.dbValue());
            if (asVoided) {
                ps.setString(8, "测试作废");
                ps.setString(9, com.billing.infra.Formatters.toDb(txn.txnTime()));
            } else {
                ps.setNull(8, java.sql.Types.VARCHAR);
                ps.setNull(9, java.sql.Types.VARCHAR);
            }
            ps.setString(10, txn.source().dbValue());
            ps.setString(11, com.billing.infra.Formatters.toDb(txn.txnTime()));
            ps.setString(12, com.billing.infra.Formatters.toDb(txn.txnTime()));
            ps.executeUpdate();
        }
    }

    private long initialBalance(Database database, long accountId) throws SQLException {
        String querySql = "SELECT initial_balance_minor FROM account WHERE id = ?";
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(querySql)) {
            ps.setLong(1, accountId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : Long.MIN_VALUE;
            }
        }
    }

    private long computedBalance(Database database, long accountId) throws SQLException {
        String querySql = "SELECT computed_balance_minor FROM v_account_ledger_balance WHERE account_id = ?";
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(querySql)) {
            ps.setLong(1, accountId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : Long.MIN_VALUE;
            }
        }
    }
}
