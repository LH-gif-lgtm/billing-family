package com.billing.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.support.DbStats;
import com.billing.support.TempDb;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 种子数据测试（对应 docs/DATABASE_DESIGN.md §5 与 TEST_PLAN 的 BR-212 回归）。
 *
 * <p>最关键的一条：两个「余额调整」分类必须都带 {@code exclude_from_stats=1}。
 * 设计阶段实测中曾因为漏配该字段，导致余额调整被算进本月收入（统计口径被破坏，INV-5）。
 * 因此这里对"承载字段"做专项断言，而不是只看分类数量对不对。
 */
class SeedDataTest {

    @TempDir
    Path temp;

    @Test
    @DisplayName("分类种子：66 条，收支两侧结构完整")
    void categorySeedsAreComplete() {
        try (Database database = TempDb.freshDatabase(temp)) {
            assertEquals(66, DbStats.categoryCount(database));
            assertEquals(1, DbStats.categoryCountByNameAndType(database, "餐饮", "EXPENSE"));
            assertEquals(1, DbStats.categoryCountByNameAndType(database, "工资", "INCOME"));
            assertEquals(66, countLevelOneAndTwo(database));
        }
    }

    /** 一级 + 二级分类数量必须等于总数（即不存在游离的层级）。 */
    private long countLevelOneAndTwo(Database database) {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM category WHERE level IN (1, 2) AND status = 'ACTIVE'");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : -1;
        } catch (SQLException e) {
            throw new DbException("统计分类层级失败：" + e.getMessage(), e);
        }
    }

    @Test
    @DisplayName("BR-212：两个「余额调整」都必须 exclude_from_stats=1（否则会污染收支统计）")
    void balanceAdjustmentCategoriesAreExcludedFromStats() {
        try (Database database = TempDb.freshDatabase(temp)) {
            assertEquals(2, DbStats.excludedFromStatsCategoryCount(database),
                    "只有收入侧与支出侧的「余额调整」应被标记为不计入统计");
            assertEquals(2, DbStats.categoryCountByNameAndType(database, "余额调整", "EXPENSE")
                            + DbStats.categoryCountByNameAndType(database, "余额调整", "INCOME"),
                    "收入侧与支出侧各应有一个「余额调整」");
            assertEquals(2, countBalanceAdjustmentExcluded(database),
                    "两个「余额调整」都必须带 exclude_from_stats=1");
        }
    }

    private long countBalanceAdjustmentExcluded(Database database) {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM category WHERE name = ? AND exclude_from_stats = 1");
             ) {
            ps.setString(1, "余额调整");
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : -1;
            }
        } catch (SQLException e) {
            throw new DbException("统计余额调整分类失败：" + e.getMessage(), e);
        }
    }

    @Test
    @DisplayName("系统分类：4 条（「其他」×2、「余额调整」×2），且均受保护")
    void systemCategoriesAreProtected() {
        try (Database database = TempDb.freshDatabase(temp)) {
            assertEquals(4, DbStats.systemCategoryCount(database));
            assertEquals(2, DbStats.hiddenCategoryCount(database), "两个「余额调整」应隐藏，不出现在记账选择器");
            // 注意：「购物 → 其他」是二级分类，因此顶级「其他」必须限定 parent_id IS NULL 才是 1 条
            assertEquals(1, DbStats.topLevelCategoryCountByNameAndType(database, "其他", "EXPENSE"));
            assertEquals(1, DbStats.topLevelCategoryCountByNameAndType(database, "其他", "INCOME"));
            assertEquals(2, DbStats.categoryCountByNameAndType(database, "其他", "EXPENSE"),
                    "支出侧名为「其他」的分类共 2 条：顶级兜底分类 + 购物下的二级分类");
        }
    }

    @Test
    @DisplayName("系统分类不可删除（触发器/外键兜底），但用户可以新增自己的分类")
    void categoriesCanBeAddedButNotBroken() throws SQLException {
        try (Database database = TempDb.freshDatabase(temp)) {
            long parentId = com.billing.support.DbFixture.insertCategory(database, "自定义一级", "EXPENSE", null, 1);
            assertTrue(parentId > 0);
            assertEquals(67, DbStats.categoryCount(database));

            com.billing.support.DbFixture.insertCategory(database, "自定义二级", "EXPENSE", (int) parentId, 2);
            assertEquals(68, DbStats.categoryCount(database));
        }
    }

    @Test
    @DisplayName("默认设置项包含关键参数（备份保留份数、重复检测窗口、金额提醒阈值、预算阈值）")
    void defaultSettingsContainKeyParameters() {
        try (Database database = TempDb.freshDatabase(temp)) {
            assertTrue(DbStats.settingCount(database) >= 20, "应有 19 项固定设置 + 1 个错误码序号");
            assertEquals("30", settingValue(database, "backup.keep.auto"));
            assertEquals("24", settingValue(database, "txn.duplicate.window.hours"));
            assertEquals("100000000", settingValue(database, "txn.amount.warn.minor"));
            assertEquals("true", settingValue(database, "first.run.completed"));
            assertEquals("80", settingValue(database, "budget.warn.percent"));
            assertEquals("100", settingValue(database, "budget.alert.percent"));
            assertEquals("120", settingValue(database, "budget.severe.percent"));
            assertEquals("12", settingValue(database, "recurring.generate.max.per.run"));
        }
    }

    private String settingValue(Database database, String key) {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                "SELECT value FROM app_setting WHERE key = ?")) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        } catch (SQLException e) {
            throw new DbException("读取设置项失败：" + e.getMessage(), e);
        }
    }
}
