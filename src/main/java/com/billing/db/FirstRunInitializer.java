package com.billing.db;

import com.billing.infra.Formatters;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 首次运行初始化（跟在一个事务里完成，失败则全部不生效）。
 *
 * <p>它创建三样东西：
 * <ol>
 *   <li><b>默认账户「现金」</b>——没有账户就无法记账，让用户第一次打开就能用；</li>
 *   <li><b>默认成员「我」</b>——记账表单默认选中，减少点击；</li>
 *   <li><b>默认设置项</b>——把可调参数集中入库，使设置随备份一起迁移。</li>
 * </ol>
 *
 * <p>分类种子数据不在这里：它属于数据库结构的一部分，由 {@code V1__init.sql} 建立
 * （见 docs/DATABASE_DESIGN.md §5）。
 *
 * <p><b>幂等保护</b>：仅当账户表与成员表<b>都为空</b>时执行。用户把它们清空后重启程序，
 * 不会被"凭空冒出来的默认账户"打扰（且账户受"至少保留一个启用账户"的触发器保护，
 * 正常操作下不可能为空）。
 */
public final class FirstRunInitializer {

    private static final Logger log = LoggerFactory.getLogger(FirstRunInitializer.class);

    private final ConnectionManager connections;
    private final TxManager transactions;
    private final String ownerSid;
    private final int databaseVersion;

    public FirstRunInitializer(ConnectionManager connections, TxManager transactions,
                               String ownerSid, int databaseVersion) {
        this.connections = connections;
        this.transactions = transactions;
        this.ownerSid = ownerSid;
        this.databaseVersion = databaseVersion;
    }

    /** 需要时执行初始化；返回是否真的执行了。 */
    public boolean initializeIfNeeded() {
        if (!isEmptyDatabase()) {
            return false;
        }
        if (ownerSid == null || ownerSid.isBlank()) {
            throw new DbException("首次初始化缺少当前 Windows SID，拒绝创建无所有权标记的账本");
        }
        transactions.inTransaction(() -> {
            Connection connection = connections.writeConnection();
            String now = Formatters.toDb(Formatters.now());
            insertDefaultAccount(connection, now);
            insertDefaultMember(connection, now);
            insertDefaultSettings(connection, now);
            insertFamilySecurityDefaults(connection, now);
            // 所有权标记与业务种子数据在同一个事务内：要么全部成功，要么全部回滚。
            LedgerOwnershipStore.initialize(connection, ownerSid, databaseVersion);
            return null;
        });
        log.info("首次运行初始化完成：已创建默认账户「现金」、默认成员「我」、默认设置项与账本所有权标记");
        return true;
    }

    private boolean isEmptyDatabase() {
        String accountCountSql = "SELECT COUNT(*) FROM account";
        String memberCountSql = "SELECT COUNT(*) FROM member";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(accountCountSql);
             ResultSet rs = ps.executeQuery()) {
            if (rs.next() && rs.getInt(1) > 0) {
                return false;
            }
        } catch (SQLException e) {
            throw new DbException("读取账户数量失败：" + e.getMessage(), e);
        }
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(memberCountSql);
             ResultSet rs = ps.executeQuery()) {
            return !rs.next() || rs.getInt(1) == 0;
        } catch (SQLException e) {
            throw new DbException("读取成员数量失败：" + e.getMessage(), e);
        }
    }

    private void insertDefaultAccount(Connection connection, String now) {
        String insertSql = "INSERT INTO account(name, type, initial_balance_minor, balance_minor, status, sort_order, created_at, updated_at) VALUES(?,?,?,?,?,?,?,?)";
        try (PreparedStatement ps = connection.prepareStatement(insertSql)) {
            ps.setString(1, "现金");
            ps.setString(2, "CASH");
            ps.setLong(3, 0L);
            ps.setLong(4, 0L);
            ps.setString(5, "ACTIVE");
            ps.setInt(6, 1);
            ps.setString(7, now);
            ps.setString(8, now);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("创建默认账户失败：" + e.getMessage(), e);
        }
    }

    private void insertDefaultMember(Connection connection, String now) {
        String insertSql = "INSERT INTO member(name, status, is_default, sort_order, created_at, updated_at) VALUES(?,?,?,?,?,?)";
        try (PreparedStatement ps = connection.prepareStatement(insertSql)) {
            ps.setString(1, "我");
            ps.setString(2, "ACTIVE");
            ps.setInt(3, 1);
            ps.setInt(4, 1);
            ps.setString(5, now);
            ps.setString(6, now);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("创建默认成员失败：" + e.getMessage(), e);
        }
    }

    /** 默认设置项（键、值、类型）。数值单位见括号说明。 */
    private static final List<SettingSeed> SETTING_SEEDS = List.of(
            new SettingSeed("ui.theme", "LIGHT", "STRING"),
            new SettingSeed("ui.font.scale", "1.0", "DECIMAL"),
            new SettingSeed("txn.list.page.size", "50", "INT"),
            new SettingSeed("txn.amount.warn.minor", "100000000", "INT"),
            new SettingSeed("txn.amount.warn.multiple", "10", "INT"),
            new SettingSeed("txn.duplicate.window.hours", "24", "INT"),
            new SettingSeed("txn.duplicate.remark.similarity", "60", "INT"),
            new SettingSeed("txn.negative.balance.warn", "true", "BOOL"),
            new SettingSeed("date.future.warn.days", "1", "INT"),
            new SettingSeed("date.min.year", "2000", "INT"),
            new SettingSeed("date.past.warn.years", "5", "INT"),
            new SettingSeed("budget.warn.percent", "80", "INT"),
            new SettingSeed("budget.alert.percent", "100", "INT"),
            new SettingSeed("budget.severe.percent", "120", "INT"),
            new SettingSeed("recurring.generate.max.per.run", "12", "INT"),
            new SettingSeed("backup.daily.enabled", "true", "BOOL"),
            new SettingSeed("backup.keep.auto", "30", "INT"),
            new SettingSeed("backup.keep.preop", "20", "INT"),
            new SettingSeed("backup.keep.prerestore", "10", "INT"),
            new SettingSeed("first.run.completed", "true", "BOOL"));

    private record SettingSeed(String key, String value, String valueType) {
    }

    private void insertDefaultSettings(Connection connection, String now) {
        String insertSql = "INSERT INTO app_setting(key, value, value_type, updated_at) VALUES(?,?,?,?)";
        try (PreparedStatement ps = connection.prepareStatement(insertSql)) {
            for (SettingSeed seed : SETTING_SEEDS) {
                ps.setString(1, seed.key());
                ps.setString(2, seed.value());
                ps.setString(3, seed.valueType());
                ps.setString(4, now);
                ps.addBatch();
            }
            // 错误码序号按年份初始化，便于用户报错时按编号检索日志
            ps.setString(1, errorSequenceKey(LocalDate.now().getYear()));
            ps.setString(2, "0");
            ps.setString(3, "INT");
            ps.setString(4, now);
            ps.addBatch();
            ps.executeBatch();
        } catch (SQLException e) {
            throw new DbException("写入默认设置失败：" + e.getMessage(), e);
        }
    }

    private void insertFamilySecurityDefaults(Connection connection, String now) {
        try (PreparedStatement check = connection.prepareStatement(
                "SELECT 1 FROM sqlite_master WHERE type='table' AND name='user_identity'");
             ResultSet result = check.executeQuery()) {
            if (!result.next()) return;
        } catch (SQLException e) {
            throw new DbException("检查家庭安全结构失败：" + e.getMessage(), e);
        }
        String sql = "INSERT OR IGNORE INTO user_identity(household_id,member_id,role,status,requires_setup,created_at,updated_at) "
                + "SELECT 1,id,'ADMIN','PENDING',1,?,? FROM member WHERE is_default=1; "
                + "INSERT OR IGNORE INTO resource_access(resource_type,resource_id,household_id,owner_member_id,visibility,created_at,updated_at) "
                + "SELECT 'ACCOUNT',a.id,1,m.id,'PRIVATE',?,? FROM account a JOIN member m ON m.is_default=1";
        for (String statement : sql.split(";")) {
            try (PreparedStatement ps = connection.prepareStatement(statement)) {
                ps.setString(1, now); ps.setString(2, now); ps.executeUpdate();
            } catch (SQLException e) {
                throw new DbException("创建家庭安全默认数据失败：" + e.getMessage(), e);
            }
        }
    }

    /** 错误码序号的键名（如 {@code error.seq.2026}）。 */
    public static String errorSequenceKey(int year) {
        return "error.seq." + year;
    }

    /** 供设置服务使用：默认设置项数量（含按年生成的错误码序号）。 */
    static int defaultSettingCount() {
        return SETTING_SEEDS.size() + 1;
    }
}
