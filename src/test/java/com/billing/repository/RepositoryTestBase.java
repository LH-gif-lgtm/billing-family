package com.billing.repository;

import com.billing.db.Database;
import com.billing.domain.Account;
import com.billing.domain.AccountType;
import com.billing.domain.Category;
import com.billing.domain.CategoryType;
import com.billing.domain.LedgerEffects;
import com.billing.domain.Money;
import com.billing.domain.Txn;
import com.billing.support.TempDb;
import java.nio.file.Path;
import java.sql.SQLException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;

/**
 * 仓储层测试基类：准备一个已建库的真实文件数据库，并装配各仓储。
 *
 * <p>用真实文件库而不是内存库：分页、外键、触发器与 WAL 语义都与文件相关，内存库会得到
 * "通过但不可信"的结果（与阶段 3 的取舍一致）。
 *
 * <p>种子数据使用固定 id（由 {@code V1__init.sql} 指定），因此这里通过"按名称查找"来取 id，
 * 而不是硬编码数字——种子调整时测试不会静默错位。
 */
abstract class RepositoryTestBase {

    @TempDir
    Path temp;

    protected Database database;
    protected AccountRepository accounts;
    protected CategoryRepository categories;
    protected MemberRepository members;
    protected TxnRepository txns;

    /** 种子里的「现金」账户。 */
    protected long cashId;
    /** 测试自行创建的「银行卡」账户（初始 2000 元）。 */
    protected long bankId;
    /** 种子里的「餐饮 → 买菜」二级分类。 */
    protected long foodId;
    /** 种子里的「餐饮」一级分类。 */
    protected long foodParentId;
    /** 种子里的「工资」一级分类。 */
    protected long salaryId;
    /** 种子里的默认成员「我」。 */
    protected long meId;

    @BeforeEach
    void setUpRepositoryTest() throws SQLException {
        database = TempDb.freshDatabase(temp);
        accounts = new AccountRepository(database.connections());
        categories = new CategoryRepository(database.connections());
        members = new MemberRepository(database.connections());
        txns = new TxnRepository(database.connections());

        cashId = accounts.findByName("现金").orElseThrow().id();
        bankId = accounts.insert(Account.create("银行卡", AccountType.BANK_CARD, Money.parse("2000")));
        foodParentId = categoryId("餐饮", CategoryType.EXPENSE, null);
        foodId = categoryId("买菜", CategoryType.EXPENSE, foodParentId);
        salaryId = categoryId("工资", CategoryType.INCOME, null);
        meId = members.findDefault().orElseThrow().id();
    }

    @AfterEach
    void tearDownRepositoryTest() {
        if (database != null) {
            database.close();
        }
    }

    /** 按名称与父级取分类 id（不存在时直接失败，避免测试在"取到 0"的情况下继续跑）。 */
    protected long categoryId(String name, CategoryType type, Long parentId) {
        Category category = categories.findByNameAndParent(name, type, parentId)
                .orElseThrow(() -> new IllegalStateException("种子数据缺少分类：" + name));
        return category.id();
    }

    /** 插入一笔账单（不处理余额，仅用于查询类测试）。 */
    protected long insert(Txn txn) {
        return txns.insert(txn);
    }

    /** 插入一笔账单并按 {@link LedgerEffects} 更新账户余额（让账本保持自洽）。 */
    protected long insertWithEffects(Txn txn) {
        long id = txns.insert(txn);
        Txn saved = txn.id() == null ? txns.findById(id).orElseThrow() : txn;
        LedgerEffects.effects(saved).forEach(effect ->
                accounts.applyBalanceDelta(effect.accountId(), effect.deltaMinor()));
        return id;
    }
}
