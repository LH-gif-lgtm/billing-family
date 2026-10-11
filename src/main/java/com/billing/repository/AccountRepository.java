package com.billing.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.domain.Account;
import com.billing.domain.Money;
import com.billing.infra.Formatters;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 账户数据访问。
 *
 * <p><b>余额变更的唯一写入口是 {@link #applyBalanceDelta}</b>（架构测试 T-Arch-02 会守住这一点）：
 * 任何"直接设置余额"的写法都会绕过 {@code LedgerEffects} 的推导，让 INV-1（余额可解释）失效。
 * {@link #overwriteBalance} 仅供"以流水重算修复"这一条维护路径使用，调用处必须写审计（G-18）。
 *
 * <p>本类不做业务判断（名称唯一性、停用规则、初始余额能否修改都属于 Service 的职责），
 * 只负责取值、写值、以及把数据库的约束错误原样暴露给上层。
 */
public final class AccountRepository {

    private final ConnectionManager connections;

    public AccountRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    /** 新增账户，返回其 id。时间戳由本层补齐（领域对象不关心"当前时间"从哪来）。 */
    public long insert(Account account) {
        String insertSql = "INSERT INTO account(name, type, initial_balance_minor, balance_minor, status, sort_order, remark, created_at, updated_at) VALUES(?,?,?,?,?,?,?,?,?)";
        String now = Formatters.toDb(Formatters.now());
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(insertSql)) {
            ps.setString(1, account.name());
            ps.setString(2, account.type().dbValue());
            ps.setLong(3, account.initialBalanceMinor().toMinor());
            ps.setLong(4, account.balanceMinor().toMinor());
            ps.setString(5, account.status().dbValue());
            ps.setInt(6, account.sortOrder());
            JdbcSupport.setNullableString(ps, 7, account.remark());
            ps.setString(8, now);
            ps.setString(9, now);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException(friendly(e, "新增账户"), e);
        }
        return lastInsertId();
    }

    /** 更新账户的名称、类型、状态、排序与备注（不含初始余额与当前余额，两者各有专用入口）。 */
    public void update(Account account) {
        String updateSql = "UPDATE account SET name = ?, type = ?, status = ?, sort_order = ?, remark = ?, updated_at = ? WHERE id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(updateSql)) {
            ps.setString(1, account.name());
            ps.setString(2, account.type().dbValue());
            ps.setString(3, account.status().dbValue());
            ps.setInt(4, account.sortOrder());
            JdbcSupport.setNullableString(ps, 5, account.remark());
            ps.setString(6, Formatters.toDb(Formatters.now()));
            ps.setLong(7, requireId(account.id()));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException(friendly(e, "修改账户"), e);
        }
    }

    /** 修改初始余额（仅允许在账户没有任何账单时由 Service 调用，BR-405；余额随之调整）。 */
    public void updateInitialBalance(long accountId, Money initialBalance, long deltaMinor) {
        String updateSql = "UPDATE account SET initial_balance_minor = ?, balance_minor = balance_minor + ?, updated_at = ? WHERE id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(updateSql)) {
            ps.setLong(1, initialBalance.toMinor());
            ps.setLong(2, deltaMinor);
            ps.setString(3, Formatters.toDb(Formatters.now()));
            ps.setLong(4, accountId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException(friendly(e, "修改初始余额"), e);
        }
    }

    /**
     * 按效应调整余额 —— <b>余额变更的唯一常规入口</b>（G-19 / T-Arch-02）。
     *
     * <p>刻意只接受"增量"而不是"新值"：前者必须由 {@code LedgerEffects} 推导得出，
     * 后者可以被随手算错却看不出问题。
     */
    public void applyBalanceDelta(long accountId, long deltaMinor) {
        if (deltaMinor == 0) {
            return;
        }
        String updateSql = "UPDATE account SET balance_minor = balance_minor + ?, updated_at = ? WHERE id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(updateSql)) {
            ps.setLong(1, deltaMinor);
            ps.setString(2, Formatters.toDb(Formatters.now()));
            ps.setLong(3, accountId);
            if (ps.executeUpdate() == 0) {
                throw new DbException("账户不存在，无法更新余额：" + accountId);
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "更新账户余额"), e);
        }
    }

    /**
     * 直接覆盖余额 —— <b>仅用于"以流水重算修复"</b>（数据安全中心，需用户确认 + 预快照 + 审计）。
     *
     * <p>业务路径（记账、转账、修改、作废、余额调整）一律不得调用本方法。
     */
    public void overwriteBalance(long accountId, Money balance) {
        String updateSql = "UPDATE account SET balance_minor = ?, updated_at = ? WHERE id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(updateSql)) {
            ps.setLong(1, balance.requireWithinBalanceLimit().toMinor());
            ps.setString(2, Formatters.toDb(Formatters.now()));
            ps.setLong(3, accountId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException(friendly(e, "重算账户余额"), e);
        }
    }

    /**
     * 物理删除账户。
     *
     * <p><b>只应在"从未被使用过"的账户上调用</b>（无账单引用、初始余额与当前余额均为 0，
     * 见 BR-408）。是否满足条件由 {@code AccountService} 判断，本方法不做该判断；
     * 数据库触发器（T-6）与外键（RESTRICT）是第二层兜底：真有账单引用时删除会直接失败。
     */
    public void deleteById(long accountId) {
        String deleteSql = "DELETE FROM account WHERE id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(deleteSql)) {
            ps.setLong(1, accountId);
            if (ps.executeUpdate() == 0) {
                throw new DbException("删除账户失败：找不到该账户。数据没有被修改。");
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "删除账户"), e);
        }
    }

    public Optional<Account> findById(long id) {
        String querySql = "SELECT * FROM account WHERE id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(RowMappers.toAccount(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取账户"), e);
        }
    }

    /**
     * 按名称读取账户（**不按状态过滤**——它是通用查询，调用方可能是"这个名字是否已被占用"这类判断）。
     *
     * <p>但结果必须**可预期**：同名账户可能同时存在一条已停用与一条启用中，
     * 而原查询没有 ORDER BY，谁先返回由引擎决定。这里显式让"启用中"优先、再按 id，
     * 于是"取到的总是最该用的那一条"。业务上要"可用的账户"仍应使用
     * {@code AccountService.listActive()} 或检查 {@code isSelectable()}。
     */
    public Optional<Account> findByName(String name) {
        String querySql = "SELECT * FROM account WHERE name = ? ORDER BY (status = 'ACTIVE') DESC, id";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(RowMappers.toAccount(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "按名称读取账户"), e);
        }
    }

    /** 全部账户，启用在前、按排序值与 id。 */
    public List<Account> findAll() {
        String querySql = "SELECT * FROM account ORDER BY CASE status WHEN 'ACTIVE' THEN 0 ELSE 1 END, sort_order, id";
        List<Account> accounts = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                accounts.add(RowMappers.toAccount(rs));
            }
            return accounts;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取账户列表"), e);
        }
    }

    /** 启用中的账户（记账时可选的账户，G-25）。 */
    public List<Account> findActive() {
        String querySql = "SELECT * FROM account WHERE status = 'ACTIVE' ORDER BY sort_order, id";
        List<Account> accounts = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                accounts.add(RowMappers.toAccount(rs));
            }
            return accounts;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取启用账户"), e);
        }
    }

    /** 账户数量。 */
    public long count() {
        String countSql = "SELECT COUNT(*) FROM account";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(countSql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计账户"), e);
        }
    }

    /** 启用中的账户数量（用于"至少保留一个启用账户"的校验，G-27）。 */
    public long countActive() {
        String countSql = "SELECT COUNT(*) FROM account WHERE status = 'ACTIVE'";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(countSql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计启用账户"), e);
        }
    }

    /** 合计总资产（各启用账户余额之和；停用账户不计入家庭总资产展示）。 */
    public Money totalActiveBalance() {
        String sumSql = "SELECT IFNULL(SUM(balance_minor), 0) FROM account WHERE status = 'ACTIVE'";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sumSql);
             ResultSet rs = ps.executeQuery()) {
            return Money.ofMinor(rs.next() ? rs.getLong(1) : 0L);
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计总资产"), e);
        }
    }

    /** 是否存在同名账户（名称唯一性由数据库部分唯一索引兜底，这里用于给出友好提示）。 */
    public boolean existsByName(String name) {
        String querySql = "SELECT COUNT(*) FROM account WHERE name = ? AND status = 'ACTIVE'";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getLong(1) > 0;
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "检查账户重名"), e);
        }
    }

    private long lastInsertId() {
        String querySql = "SELECT last_insert_rowid()";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql);
             ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) {
                throw new DbException("新增账户后无法取回其编号");
            }
            return rs.getLong(1);
        } catch (SQLException e) {
            throw new DbException(friendly(e, "取回新增账户编号"), e);
        }
    }

    private static long requireId(Long id) {
        if (id == null) {
            throw new DbException("账户尚未保存，无法修改");
        }
        return id;
    }

    /** 把数据库约束错误翻译成用户能看懂的话（详细原因仍保留在 cause 中写入日志）。 */
    private static String friendly(SQLException e, String action) {
        String message = e.getMessage() == null ? "" : e.getMessage();
        if (message.contains("UNIQUE constraint failed") && message.contains("account")) {
            return action + "失败：已存在同名的启用账户，请换一个名称。数据没有被修改。";
        }
        if (message.contains("至少需要保留一个启用中的账户")) {
            return action + "失败：至少需要保留一个启用中的账户。数据没有被修改。";
        }
        if (message.contains("account") && message.contains("CHECK constraint failed")) {
            return action + "失败：账户信息不符合规定（名称长度、类型、余额范围或时间格式）。数据没有被修改。";
        }
        if (message.contains("FOREIGN KEY constraint failed")) {
            return action + "失败：该账户已被账单引用，无法这样操作。可改为停用。";
        }
        return action + "失败：" + message + "。数据没有被修改。";
    }
}
