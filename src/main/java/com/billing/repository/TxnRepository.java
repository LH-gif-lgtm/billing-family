package com.billing.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.domain.Money;
import com.billing.domain.PageResult;
import com.billing.domain.Txn;
import com.billing.domain.TxnQuery;
import com.billing.domain.TxnStatus;
import com.billing.domain.TxnType;
import com.billing.domain.TxnView;
import com.billing.infra.Formatters;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 账单数据访问（全系统最重要的仓储）。
 *
 * <h2>可选筛选条件怎么写：{@code IFNULL(谓词, 1)}</h2>
 * 账单查询有 10 个可选条件，常规写法是把命中的条件拼进 SQL——那属于<b>动态 SQL</b>：
 * 拼接出错会静默改变语义，也是注入的温床。这里把条件全部写死在 SQL 里，用"参数为 NULL 即忽略"表达：
 * <pre>
 *   IFNULL(txn_type IN (?, ?, ?), 1)      -- 传具体值即生效；传 NULL 则整项为真（不筛选）
 *   IFNULL(txn_time &gt;= ?, 1)
 *   IFNULL(account_id = ? OR IFNULL(target_account_id, -1) = ?, 1)
 * </pre>
 * 于是<b>整条 SQL 是固定文本</b>，条件个数与参数个数都不随输入变化，"漏拼一个 AND"这类问题
 * 从结构上消失。同时它比"忽略标志"写法更省参数：每个条件只需绑定真实值（或 NULL），
 * 不需要额外的开关参数（15 个参数 vs 33 个参数）。
 *
 * <h2>为什么 OR 里必须写成 {@code IFNULL(x, -1) = ?}</h2>
 * 转账行的 {@code target_account_id} 与所有行的 {@code category_parent_id} 都可能为 NULL，
 * 而 {@code account_id = ? OR target_account_id = ?} 在"第一个不匹配、第二个是 NULL"时求值为
 * {@code FALSE OR NULL = NULL}，再被外层的 {@code IFNULL(..., 1)} 变成"忽略筛选"——
 * 结果是"按账户筛选会匹配到所有非转账账单、按分类筛选会匹配到所有转账"，且不会报任何错。
 * 实测踩过（由界面层测试间接发现），因此这里统一用 {@code IFNULL(列, -1)} 把 NULL 变成"匹配不到"——
 * 注意 <b>OR 的每个操作数都要套</b>：只套一边仍会得到 {@code NULL OR FALSE = NULL}，筛选照样失效。
 *
 * <h2>排序为什么是 6 条语句</h2>
 * 排序字段无法参数绑定。两种可行写法：① 一条长 SQL 里放 6 个 CASE 承载"字段 × 方向"；
 * ② 6 条固定语句各带自己的 ORDER BY。本项目的安全基线要求 SQL 字面量保持简短（详见
 * docs/DESIGN.md §20.2），方案 ① 的语句会超出限制，因此采用方案 ②。它还有一个额外好处：
 * ORDER BY 直接用列，数据库可以用索引完成排序，不必对筛选结果整体排序。
 * 代价是 6 条语句的 WHERE 子句重复，因此由测试守住一致性：
 * {@code TxnRepositoryTest} 会断言"六种排序返回的行集合完全相同，只有顺序不同"。
 *
 * <h2>金额安全</h2>
 * 合计与计数都返回整数"分"，不做任何除法或百分比计算（占比属于报表层，INV-4）。
 */
public final class TxnRepository {

    /** 一次导出最多拉取的行数（防止全选导出把内存撑爆；界面会提示分批导出）。 */
    public static final int MAX_EXPORT_ROWS = 20_000;

    /** 筛选参数个数：status 2 + type 3 + 时间 2 + 账户 2 + 分类 2 + 成员 1 + 金额 2 + 关键字 1。 */
    private static final int FILTER_PARAM_COUNT = 15;

    private final ConnectionManager connections;

    public TxnRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    // =====================================================================
    // 写入
    // =====================================================================

    /** 新增账单，返回其 id。 */
    public long insert(Txn txn) {
        String insertSql = "INSERT INTO txn(txn_type, amount_minor, account_id, target_account_id, category_id, member_id, txn_time, remark, status, void_reason, voided_at, source, import_batch_id, submit_token, created_at, updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)";
        String now = Formatters.toDb(Formatters.now());
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(insertSql)) {
            ps.setString(1, txn.txnType().dbValue());
            ps.setLong(2, txn.amountMinor().requirePositive().requireWithinTxnLimit().toMinor());
            ps.setLong(3, txn.accountId());
            JdbcSupport.setNullableLong(ps, 4, txn.targetAccountId());
            JdbcSupport.setNullableLong(ps, 5, txn.categoryId());
            JdbcSupport.setNullableLong(ps, 6, txn.memberId());
            JdbcSupport.setDateTime(ps, 7, txn.txnTime());
            JdbcSupport.setNullableString(ps, 8, txn.remark());
            ps.setString(9, txn.status().dbValue());
            JdbcSupport.setNullableString(ps, 10, txn.voidReason());
            JdbcSupport.setDateTime(ps, 11, txn.voidedAt());
            ps.setString(12, txn.source().dbValue());
            JdbcSupport.setNullableLong(ps, 13, txn.importBatchId());
            JdbcSupport.setNullableString(ps, 14, txn.submitToken());
            ps.setString(15, now);
            ps.setString(16, now);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException(friendly(e, "保存账单"), e);
        }
        return lastInsertId();
    }

    /** 全字段更新账单（修改路径），返回是否真的更新了一行。 */
    public boolean update(Txn txn) {
        String updateSql = "UPDATE txn SET txn_type = ?, amount_minor = ?, account_id = ?, target_account_id = ?, category_id = ?, member_id = ?, txn_time = ?, remark = ?, status = ?, void_reason = ?, voided_at = ?, source = ?, import_batch_id = ?, updated_at = ? WHERE id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(updateSql)) {
            ps.setString(1, txn.txnType().dbValue());
            ps.setLong(2, txn.amountMinor().requirePositive().requireWithinTxnLimit().toMinor());
            ps.setLong(3, txn.accountId());
            JdbcSupport.setNullableLong(ps, 4, txn.targetAccountId());
            JdbcSupport.setNullableLong(ps, 5, txn.categoryId());
            JdbcSupport.setNullableLong(ps, 6, txn.memberId());
            JdbcSupport.setDateTime(ps, 7, txn.txnTime());
            JdbcSupport.setNullableString(ps, 8, txn.remark());
            ps.setString(9, txn.status().dbValue());
            JdbcSupport.setNullableString(ps, 10, txn.voidReason());
            JdbcSupport.setDateTime(ps, 11, txn.voidedAt());
            ps.setString(12, txn.source().dbValue());
            JdbcSupport.setNullableLong(ps, 13, txn.importBatchId());
            ps.setString(14, Formatters.toDb(Formatters.now()));
            ps.setLong(15, requireId(txn.id()));
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "修改账单"), e);
        }
    }

    /**
     * 作废账单（BR-309/310）。
     *
     * <p>{@code WHERE status = 'NORMAL'} 是刻意的：并发或重复点击时第二次作废会返回"没有行被更新"，
     * Service 据此报"这笔账单已被作废"，而不是静默成功（BR-318）。
     *
     * @return 是否真的把一笔正常账单改为作废
     */
    public boolean markVoid(long txnId, String reason, LocalDateTime voidedAt) {
        String updateSql = "UPDATE txn SET status = 'VOID', void_reason = ?, voided_at = ?, updated_at = ? WHERE id = ? AND status = 'NORMAL'";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(updateSql)) {
            ps.setString(1, reason);
            JdbcSupport.setDateTime(ps, 2, voidedAt);
            ps.setString(3, Formatters.toDb(Formatters.now()));
            ps.setLong(4, txnId);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "作废账单"), e);
        }
    }

    /** 撤销作废（BR-312）：仅对已作废的账单生效。 */
    public boolean unvoid(long txnId) {
        String updateSql = "UPDATE txn SET status = 'NORMAL', void_reason = NULL, voided_at = NULL, updated_at = ? WHERE id = ? AND status = 'VOID'";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(updateSql)) {
            ps.setString(1, Formatters.toDb(Formatters.now()));
            ps.setLong(2, txnId);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "撤销作废"), e);
        }
    }

    /** 整批作废（导入撤销、批量操作使用；调用方需保证在事务内）。 */
    public int markVoidByBatch(long importBatchId, String reason, LocalDateTime voidedAt) {
        String updateSql = "UPDATE txn SET status = 'VOID', void_reason = ?, voided_at = ?, updated_at = ? WHERE import_batch_id = ? AND status = 'NORMAL'";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(updateSql)) {
            ps.setString(1, reason);
            JdbcSupport.setDateTime(ps, 2, voidedAt);
            ps.setString(3, Formatters.toDb(Formatters.now()));
            ps.setLong(4, importBatchId);
            return ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException(friendly(e, "撤销导入批次"), e);
        }
    }

    // =====================================================================
    // 单条读取
    // =====================================================================

    public Optional<Txn> findById(long id) {
        String querySql = "SELECT * FROM txn WHERE id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(RowMappers.toTxn(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取账单"), e);
        }
    }

    public Optional<TxnView> findViewById(long id) {
        String querySql = "SELECT * FROM v_txn_detail WHERE id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(RowMappers.toTxnView(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取账单详情"), e);
        }
    }

    /** 按幂等令牌查找（防重复提交的兜底查询）。 */
    public Optional<Txn> findBySubmitToken(String token) {
        String querySql = "SELECT * FROM txn WHERE submit_token = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setString(1, token);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(RowMappers.toTxn(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "按提交令牌读取账单"), e);
        }
    }

    /** 某个导入批次包含的账单。 */
    public List<Txn> findByImportBatch(long importBatchId) {
        String querySql = "SELECT * FROM txn WHERE import_batch_id = ? ORDER BY id";
        List<Txn> txns = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setLong(1, importBatchId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    txns.add(RowMappers.toTxn(rs));
                }
            }
            return txns;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取导入批次账单"), e);
        }
    }

    // =====================================================================
    // 查询（分页 / 合计 / 计数）
    // =====================================================================

    /**
     * 分页查询账单。
     *
     * <p>先取总数（页脚"共 N 笔"与分页控件需要），再取当页数据。两者使用同一套筛选绑定，
     * 因此不可能出现"总数与列表口径不一致"。
     */
    public PageResult<TxnView> search(TxnQuery query) {
        long total = count(query);
        if (total == 0) {
            return PageResult.empty(query.page(), query.pageSize());
        }
        List<TxnView> items = new ArrayList<>();
        try (PreparedStatement ps = openSearchStatement(query)) {
            int index = bindFilters(ps, query);
            ps.setInt(index++, query.pageSize());
            ps.setInt(index, query.offset());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    items.add(RowMappers.toTxnView(rs));
                }
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "查询账单"), e);
        }
        return new PageResult<>(items, query.page(), query.pageSize(), total);
    }

    /**
     * 依据排序字段与方向打开查询语句（6 种固定语句）。
     *
     * <p>每条语句的筛选部分完全一致，只有 ORDER BY 不同；一致性由测试守住
     * （六种排序必须返回相同的行集合）。这样排序走索引，且不存在动态 SQL。
     */
    private PreparedStatement openSearchStatement(TxnQuery query) throws SQLException {
        Connection connection = connections.writeConnection();
        return switch (query.sortField()) {
            case TIME -> query.descending()
                    ? connection.prepareStatement("SELECT * FROM v_txn_detail WHERE IFNULL(status IN (?, ?), 1) AND IFNULL(txn_type IN (?, ?, ?), 1) AND IFNULL(txn_time >= ?, 1) AND IFNULL(txn_time < ?, 1) AND IFNULL(account_id = ? OR IFNULL(target_account_id, -1) = ?, 1) AND IFNULL(IFNULL(category_id, -1) = ? OR IFNULL(category_parent_id, -1) = ?, 1) AND IFNULL(member_id = ?, 1) AND IFNULL(amount_minor >= ?, 1) AND IFNULL(amount_minor <= ?, 1) AND IFNULL(remark, '') LIKE IFNULL(?, '%') ESCAPE '\\' ORDER BY txn_time DESC, id DESC LIMIT ? OFFSET ?")
                    : connection.prepareStatement("SELECT * FROM v_txn_detail WHERE IFNULL(status IN (?, ?), 1) AND IFNULL(txn_type IN (?, ?, ?), 1) AND IFNULL(txn_time >= ?, 1) AND IFNULL(txn_time < ?, 1) AND IFNULL(account_id = ? OR IFNULL(target_account_id, -1) = ?, 1) AND IFNULL(IFNULL(category_id, -1) = ? OR IFNULL(category_parent_id, -1) = ?, 1) AND IFNULL(member_id = ?, 1) AND IFNULL(amount_minor >= ?, 1) AND IFNULL(amount_minor <= ?, 1) AND IFNULL(remark, '') LIKE IFNULL(?, '%') ESCAPE '\\' ORDER BY txn_time ASC, id DESC LIMIT ? OFFSET ?");
            case AMOUNT -> query.descending()
                    ? connection.prepareStatement("SELECT * FROM v_txn_detail WHERE IFNULL(status IN (?, ?), 1) AND IFNULL(txn_type IN (?, ?, ?), 1) AND IFNULL(txn_time >= ?, 1) AND IFNULL(txn_time < ?, 1) AND IFNULL(account_id = ? OR IFNULL(target_account_id, -1) = ?, 1) AND IFNULL(IFNULL(category_id, -1) = ? OR IFNULL(category_parent_id, -1) = ?, 1) AND IFNULL(member_id = ?, 1) AND IFNULL(amount_minor >= ?, 1) AND IFNULL(amount_minor <= ?, 1) AND IFNULL(remark, '') LIKE IFNULL(?, '%') ESCAPE '\\' ORDER BY amount_minor DESC, id DESC LIMIT ? OFFSET ?")
                    : connection.prepareStatement("SELECT * FROM v_txn_detail WHERE IFNULL(status IN (?, ?), 1) AND IFNULL(txn_type IN (?, ?, ?), 1) AND IFNULL(txn_time >= ?, 1) AND IFNULL(txn_time < ?, 1) AND IFNULL(account_id = ? OR IFNULL(target_account_id, -1) = ?, 1) AND IFNULL(IFNULL(category_id, -1) = ? OR IFNULL(category_parent_id, -1) = ?, 1) AND IFNULL(member_id = ?, 1) AND IFNULL(amount_minor >= ?, 1) AND IFNULL(amount_minor <= ?, 1) AND IFNULL(remark, '') LIKE IFNULL(?, '%') ESCAPE '\\' ORDER BY amount_minor ASC, id DESC LIMIT ? OFFSET ?");
            case CREATED_AT -> query.descending()
                    ? connection.prepareStatement("SELECT * FROM v_txn_detail WHERE IFNULL(status IN (?, ?), 1) AND IFNULL(txn_type IN (?, ?, ?), 1) AND IFNULL(txn_time >= ?, 1) AND IFNULL(txn_time < ?, 1) AND IFNULL(account_id = ? OR IFNULL(target_account_id, -1) = ?, 1) AND IFNULL(IFNULL(category_id, -1) = ? OR IFNULL(category_parent_id, -1) = ?, 1) AND IFNULL(member_id = ?, 1) AND IFNULL(amount_minor >= ?, 1) AND IFNULL(amount_minor <= ?, 1) AND IFNULL(remark, '') LIKE IFNULL(?, '%') ESCAPE '\\' ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?")
                    : connection.prepareStatement("SELECT * FROM v_txn_detail WHERE IFNULL(status IN (?, ?), 1) AND IFNULL(txn_type IN (?, ?, ?), 1) AND IFNULL(txn_time >= ?, 1) AND IFNULL(txn_time < ?, 1) AND IFNULL(account_id = ? OR IFNULL(target_account_id, -1) = ?, 1) AND IFNULL(IFNULL(category_id, -1) = ? OR IFNULL(category_parent_id, -1) = ?, 1) AND IFNULL(member_id = ?, 1) AND IFNULL(amount_minor >= ?, 1) AND IFNULL(amount_minor <= ?, 1) AND IFNULL(remark, '') LIKE IFNULL(?, '%') ESCAPE '\\' ORDER BY created_at ASC, id DESC LIMIT ? OFFSET ?");
        };
    }

    /** 满足条件的账单总数（与 {@link #search} 使用同一套筛选绑定）。 */
    public long count(TxnQuery query) {
        String countSql = "SELECT COUNT(*) FROM v_txn_detail WHERE IFNULL(status IN (?, ?), 1) AND IFNULL(txn_type IN (?, ?, ?), 1) AND IFNULL(txn_time >= ?, 1) AND IFNULL(txn_time < ?, 1) AND IFNULL(account_id = ? OR IFNULL(target_account_id, -1) = ?, 1) AND IFNULL(IFNULL(category_id, -1) = ? OR IFNULL(category_parent_id, -1) = ?, 1) AND IFNULL(member_id = ?, 1) AND IFNULL(amount_minor >= ?, 1) AND IFNULL(amount_minor <= ?, 1) AND IFNULL(remark, '') LIKE IFNULL(?, '%') ESCAPE '\\'";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(countSql)) {
            bindFilters(ps, query);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计账单数量"), e);
        }
    }

    /**
     * 按类型汇总（<b>统计口径</b>，INV-5）：只统计"收入/支出且计入统计"的账单。
     *
     * <p>与 {@link #sumListedByType} 是两件事，刻意分开：
     * <ul>
     *   <li>本方法回答"这段时间收入多少、支出多少"——「余额调整」绝不能被算进去，
     *       否则用户会以为这个月赚了很多（INV-5）；转账同样不属于收支。</li>
     *   <li>{@link #sumListedByType} 回答"这一屏列出来的账单加起来是多少"——
     *       列的每一行都可见，合计理应包含它们，包括余额调整。</li>
     * </ul>
     * 让两者签名也不同（一个按日期范围，一个按完整筛选条件），是为了避免误用：
     * 报表只需要时间范围，而列表页脚必须与列表的筛选条件完全一致。
     */
    public List<AmountByType> sumStatsByType(LocalDate from, LocalDate to) {
        String sumSql = "SELECT txn_type, COUNT(*), SUM(amount_minor) FROM v_txn_detail WHERE status='NORMAL' AND exclude_from_stats=0 AND txn_type<>'TRANSFER' AND IFNULL(txn_time>=?,1) AND IFNULL(txn_time<?,1) GROUP BY txn_type";
        List<AmountByType> totals = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sumSql)) {
            JdbcSupport.setDateTime(ps, 1, from == null ? null : from.atStartOfDay());
            JdbcSupport.setDateTime(ps, 2, to == null ? null : to.plusDays(1).atStartOfDay());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    totals.add(new AmountByType(TxnType.fromDb(rs.getString(1)), rs.getLong(2),
                            Money.ofMinor(JdbcSupport.getLongOrZero(rs, 3))));
                }
            }
            return totals;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计收支合计"), e);
        }
    }

    /**
     * 按类型汇总（<b>列表页脚口径</b>）：当前筛选条件下的全部行，含「余额调整」与转账。
     */
    public List<AmountByType> sumListedByType(TxnQuery query) {
        String sumSql = "SELECT txn_type, COUNT(*), SUM(amount_minor) FROM v_txn_detail WHERE IFNULL(status IN (?, ?), 1) AND IFNULL(txn_type IN (?, ?, ?), 1) AND IFNULL(txn_time >= ?, 1) AND IFNULL(txn_time < ?, 1) AND IFNULL(account_id = ? OR IFNULL(target_account_id, -1) = ?, 1) AND IFNULL(IFNULL(category_id, -1) = ? OR IFNULL(category_parent_id, -1) = ?, 1) AND IFNULL(member_id = ?, 1) AND IFNULL(amount_minor >= ?, 1) AND IFNULL(amount_minor <= ?, 1) AND IFNULL(remark, '') LIKE IFNULL(?, '%') ESCAPE '\\' GROUP BY txn_type";
        List<AmountByType> totals = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sumSql)) {
            bindFilters(ps, query);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    totals.add(new AmountByType(TxnType.fromDb(rs.getString(1)), rs.getLong(2),
                            Money.ofMinor(JdbcSupport.getLongOrZero(rs, 3))));
                }
            }
            return totals;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计账单金额"), e);
        }
    }

    // =====================================================================
    // 预算口径（阶段 10）
    // =====================================================================

    /**
     * 预算口径的总支出（BR-704/706）：只含"支出 + 正常 + 计入统计"。
     *
     * <p>转账与「余额调整」天然被排除：前者不是收支，后者带 {@code exclude_from_stats=1}。
     * 查询走 {@code v_txn_detail} 这个视图，与 {@link #sumStatsByType} 用的是<b>同一套口径</b>——
     * 两条路径各写一份 WHERE 迟早会分叉，而"预算和报表对不上"是用户最难判断谁对谁错的一类问题。
     */
    public Money sumBudgetExpense(LocalDate from, LocalDate to) {
        String sumSql = "SELECT SUM(amount_minor) FROM v_txn_detail WHERE status='NORMAL' AND exclude_from_stats=0 AND txn_type='EXPENSE' AND IFNULL(txn_time>=?,1) AND IFNULL(txn_time<?,1)";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sumSql)) {
            JdbcSupport.setDateTime(ps, 1, from == null ? null : from.atStartOfDay());
            JdbcSupport.setDateTime(ps, 2, to == null ? null : to.plusDays(1).atStartOfDay());
            try (ResultSet rs = ps.executeQuery()) {
                return Money.ofMinor(rs.next() ? JdbcSupport.getLongOrZero(rs, 1) : 0L);
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计预算已用额"), e);
        }
    }

    /**
     * 某个分类（含其子分类，BR-703/509）在周期内的预算口径支出。
     *
     * <p>与账单列表的分类筛选同一套判断（{@code category_id = ? OR category_parent_id = ?}），
     * 因此"给餐饮设预算"统计到的就是"餐饮 + 餐饮下的买菜/下馆子"。
     */
    public Money sumBudgetExpenseByCategory(LocalDate from, LocalDate to, long categoryId) {
        String sumSql = "SELECT SUM(amount_minor) FROM v_txn_detail WHERE status='NORMAL' AND exclude_from_stats=0 AND txn_type='EXPENSE' AND IFNULL(txn_time>=?,1) AND IFNULL(txn_time<?,1) AND (category_id = ? OR category_parent_id = ?)";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sumSql)) {
            JdbcSupport.setDateTime(ps, 1, from == null ? null : from.atStartOfDay());
            JdbcSupport.setDateTime(ps, 2, to == null ? null : to.plusDays(1).atStartOfDay());
            ps.setLong(3, categoryId);
            ps.setLong(4, categoryId);
            try (ResultSet rs = ps.executeQuery()) {
                return Money.ofMinor(rs.next() ? JdbcSupport.getLongOrZero(rs, 1) : 0L);
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计分类预算已用额"), e);
        }
    }

    /**
     * 周期内<b>每个分类</b>的预算口径支出（一次查完）。
     *
     * <p>预算页要显示 N 条预算的已用额，逐条查询就是 N 次往返；这里一次取回全部分类的合计，
     * 由服务层按"一级分类 = 自身 + 子分类"归并（它本来就要读分类树来显示名称与路径）。
     */
    public List<CategoryExpense> sumBudgetExpenseByCategory(LocalDate from, LocalDate to) {
        String sumSql = "SELECT category_id, SUM(amount_minor) FROM v_txn_detail WHERE status='NORMAL' AND exclude_from_stats=0 AND txn_type='EXPENSE' AND IFNULL(txn_time>=?,1) AND IFNULL(txn_time<?,1) AND category_id IS NOT NULL GROUP BY category_id";
        List<CategoryExpense> expenses = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sumSql)) {
            JdbcSupport.setDateTime(ps, 1, from == null ? null : from.atStartOfDay());
            JdbcSupport.setDateTime(ps, 2, to == null ? null : to.plusDays(1).atStartOfDay());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    expenses.add(new CategoryExpense(rs.getLong(1),
                            Money.ofMinor(JdbcSupport.getLongOrZero(rs, 2))));
                }
            }
            return expenses;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计各分类预算已用额"), e);
        }
    }

    /** 某分类在周期内的预算口径支出（分）。 */
    public record CategoryExpense(long categoryId, Money amount) {
    }

    /**
     * 按当前条件取出全部账单（导出使用）。
     *
     * <p>通过反复调用 {@link #search} 逐页拉取，而不是另写一条不分页的 SQL：这样导出内容与
     * 界面所见<b>必然一致</b>，也不会多出一份需要同步维护的筛选条件。
     */
    public List<TxnView> fetchAll(TxnQuery query, int maxRows) {
        int limit = Math.min(Math.max(1, maxRows), MAX_EXPORT_ROWS);
        List<TxnView> all = new ArrayList<>();
        int page = 1;
        while (all.size() < limit) {
            int remaining = limit - all.size();
            TxnQuery paged = query.toBuilder()
                    .page(page)
                    .pageSize(Math.min(remaining, TxnQuery.MAX_PAGE_SIZE))
                    .build();
            PageResult<TxnView> result = search(paged);
            all.addAll(result.items());
            if (!result.hasNext() || result.items().isEmpty()) {
                break;
            }
            page++;
        }
        return all;
    }

    // =====================================================================
    // 重复检测与引用统计
    // =====================================================================

    /**
     * 找出"疑似重复"的候选账单（同账户、同金额、时间在给定窗口内、且未作废）。
     *
     * <p>只做 SQL 能可靠表达的部分；备注相似度由 Service 计算——把模糊比较放进 SQL
     * 会让规则难以测试，也容易误报（G-09 要求"提示而不阻断"）。
     */
    public List<TxnView> findSimilar(long accountId, Money amount, LocalDateTime center,
                                    int windowHours, int limit) {
        String querySql = "SELECT * FROM v_txn_detail WHERE status = 'NORMAL' AND account_id = ? AND amount_minor = ? AND txn_time >= ? AND txn_time <= ? ORDER BY txn_time DESC LIMIT ?";
        List<TxnView> candidates = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setLong(1, accountId);
            ps.setLong(2, amount.toMinor());
            JdbcSupport.setDateTime(ps, 3, center.minusHours(windowHours));
            JdbcSupport.setDateTime(ps, 4, center.plusHours(windowHours));
            ps.setInt(5, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    candidates.add(RowMappers.toTxnView(rs));
                }
            }
            return candidates;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "检测重复账单"), e);
        }
    }

    /**
     * 账户余额的构成分解（BR-412，账户详情页"余额构成"）。
     *
     * <p>用五条<b>各自独立、都很短</b>的聚合语句，而不是一条带多个 CASE 的长 SQL：
     * 一是安全基线要求 SQL 字面量简短（DESIGN §20.2），二是每个数字都能被单独看懂与核对——
     * "用户能自己解释余额怎么来的"正是 INV-1 的界面体现。代价是 5 次本地查询，微秒级。
     */
    public BalanceBreakdownRaw balanceBreakdown(long accountId, long initialMinor, long cachedMinor) {
        return new BalanceBreakdownRaw(initialMinor,
                sumIncome(accountId),
                sumExpense(accountId),
                sumTransferIn(accountId),
                sumTransferOut(accountId),
                sumAdjustment(accountId),
                cachedMinor);
    }

    private long sumIncome(long accountId) {
        String sumSql = "SELECT SUM(amount_minor) FROM v_txn_detail WHERE status='NORMAL' AND exclude_from_stats=0 AND txn_type='INCOME' AND (account_id=? OR target_account_id=?)";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sumSql)) {
            ps.setLong(1, accountId);
            ps.setLong(2, accountId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? JdbcSupport.getLongOrZero(rs, 1) : 0L;
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计账户收入"), e);
        }
    }

    private long sumExpense(long accountId) {
        String sumSql = "SELECT SUM(amount_minor) FROM v_txn_detail WHERE status='NORMAL' AND exclude_from_stats=0 AND txn_type='EXPENSE' AND (account_id=? OR target_account_id=?)";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sumSql)) {
            ps.setLong(1, accountId);
            ps.setLong(2, accountId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? JdbcSupport.getLongOrZero(rs, 1) : 0L;
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计账户支出"), e);
        }
    }

    private long sumTransferIn(long accountId) {
        String sumSql = "SELECT SUM(amount_minor) FROM v_txn_detail WHERE status='NORMAL' AND txn_type='TRANSFER' AND target_account_id=?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sumSql)) {
            ps.setLong(1, accountId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? JdbcSupport.getLongOrZero(rs, 1) : 0L;
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计账户转入"), e);
        }
    }

    private long sumTransferOut(long accountId) {
        String sumSql = "SELECT SUM(amount_minor) FROM v_txn_detail WHERE status='NORMAL' AND txn_type='TRANSFER' AND account_id=?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sumSql)) {
            ps.setLong(1, accountId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? JdbcSupport.getLongOrZero(rs, 1) : 0L;
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计账户转出"), e);
        }
    }

    /** 余额调整净额：不计入统计的分类（「余额调整」）上的收支合计，增加为正、减少为负。 */
    private long sumAdjustment(long accountId) {
        String sumSql = "SELECT SUM(signed_amount_minor) FROM v_txn_detail WHERE status='NORMAL' AND exclude_from_stats=1 AND (account_id=? OR target_account_id=?)";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sumSql)) {
            ps.setLong(1, accountId);
            ps.setLong(2, accountId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? JdbcSupport.getLongOrZero(rs, 1) : 0L;
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计账户余额调整"), e);
        }
    }

    /** 余额构成查询的原始结果（全部为"分"；由 Service 转成领域对象）。 */
    public record BalanceBreakdownRaw(long initialMinor, long incomeMinor, long expenseMinor,
                                      long transferInMinor, long transferOutMinor,
                                      long adjustmentMinor, long cachedBalanceMinor) {
    }

    /**
     * 某分类下"正常"账单的笔数与平均金额（分）。
     *
     * <p>用于异常金额判断（G-11）：新金额远高于该分类的历史平均时提示确认。
     * 样本太少时平均值没有意义，因此把笔数一并返回，由调用方决定是否采信
     * （{@code minSamples} 的判定属于业务规则，不放在 SQL 里）。
     */
    public CategoryAmountStats categoryAmountStats(long categoryId) {
        String statsSql = "SELECT COUNT(*), AVG(amount_minor) FROM txn WHERE status='NORMAL' AND category_id=?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(statsSql)) {
            ps.setLong(1, categoryId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return new CategoryAmountStats(0, 0L);
                }
                long count = rs.getLong(1);
                long average = Math.round(rs.getDouble(2));
                return new CategoryAmountStats(count, count == 0 ? 0L : average);
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计分类平均金额"), e);
        }
    }

    /** 分类金额统计的原始结果：笔数 + 平均金额（分）。 */
    public record CategoryAmountStats(long count, long averageMinor) {
    }

    /** 某账户被引用的账单笔数（含作为转入账户的情况）。 */
    public long countByAccount(long accountId) {
        String countSql = "SELECT COUNT(*) FROM txn WHERE account_id = ? OR target_account_id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(countSql)) {
            ps.setLong(1, accountId);
            ps.setLong(2, accountId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计账户账单"), e);
        }
    }

    /** 某分类（含其子分类）被引用的账单笔数（停用分类前的影响面提示）。 */
    public long countByCategoryIncludingChildren(long categoryId) {
        String countSql = "SELECT COUNT(*) FROM txn WHERE category_id = ? OR category_id IN (SELECT id FROM category WHERE parent_id = ?)";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(countSql)) {
            ps.setLong(1, categoryId);
            ps.setLong(2, categoryId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计分类账单"), e);
        }
    }

    /** 某成员被引用的账单笔数。 */
    public long countByMember(long memberId) {
        String countSql = "SELECT COUNT(*) FROM txn WHERE member_id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(countSql)) {
            ps.setLong(1, memberId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计成员账单"), e);
        }
    }

    // =====================================================================
    // 导入的重复检测（BR-910）
    // =====================================================================

    /**
     * 取一段时间内的账单键，供导入时做"与库中已有账单重复"的比对。
     *
     * <p>一次查回整段的候选，而不是每行导入去查一次：导入一千行就是一千次往返，
     * 而这段区间通常只有几十到几百笔账单，一次读完在内存里比对反而更快也更简单。
     * 备注相似度的判断留在服务层用<b>同一个算法</b>（G-09 的实现），这里只负责取数。
     */
    public List<DuplicateCandidate> findDuplicateCandidates(LocalDate from, LocalDate to) {
        String querySql = "SELECT account_id, amount_minor, txn_type, txn_time, remark FROM v_txn_detail WHERE status='NORMAL' AND txn_time>=? AND txn_time<?";
        List<DuplicateCandidate> candidates = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            JdbcSupport.setDateTime(ps, 1, from.atStartOfDay());
            JdbcSupport.setDateTime(ps, 2, to.plusDays(1).atStartOfDay());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    candidates.add(new DuplicateCandidate(rs.getLong(1), rs.getLong(2),
                            TxnType.fromDb(rs.getString(3)),
                            Formatters.parseDateTime(rs.getString(4)).orElse(null),
                            JdbcSupport.getNullableString(rs, "remark")));
                }
            }
            return candidates;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取重复检测候选"), e);
        }
    }

    /** 某个导入批次关联的账单 id（整批撤销用）。 */
    public List<Long> findIdsByImportBatch(long batchId) {
        String querySql = "SELECT id FROM txn WHERE import_batch_id = ? ORDER BY id";
        List<Long> ids = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setLong(1, batchId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ids.add(rs.getLong(1));
                }
            }
            return ids;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取批次账单"), e);
        }
    }

    /** 重复检测用的账单键（不含 id 与显示名：比对只需要这五个字段）。 */
    public record DuplicateCandidate(long accountId, long amountMinor, TxnType type,
                                    LocalDateTime txnTime, String remark) {
    }

    // =====================================================================
    // 参数绑定（只绑定"值"，不接触 SQL 文本）
    // =====================================================================

    /**
     * 绑定 15 个筛选参数，返回下一个可用占位符序号。
     *
     * <p>顺序必须与 SQL 中的占位符一致：status(2) → type(3) → 时间起(1) → 时间止(1) →
     * 账户(2) → 分类(2) → 成员(1) → 金额下限(1) → 金额上限(1) → 关键字(1)。
     * 传 NULL 表示"该条件不参与筛选"（对应 SQL 里的 {@code IFNULL(..., 1)}）。
     */
    private int bindFilters(PreparedStatement ps, TxnQuery query) throws SQLException {
        int index = 1;
        index = bindPadded(ps, index, statusValues(query), 2);
        index = bindPadded(ps, index, typeValues(query), 3);
        JdbcSupport.setDateTime(ps, index++, query.startTimeInclusive());
        JdbcSupport.setDateTime(ps, index++, query.endTimeExclusive());
        JdbcSupport.setNullableLong(ps, index++, query.accountId());
        JdbcSupport.setNullableLong(ps, index++, query.accountId());
        JdbcSupport.setNullableLong(ps, index++, query.categoryId());
        JdbcSupport.setNullableLong(ps, index++, query.categoryId());
        JdbcSupport.setNullableLong(ps, index++, query.memberId());
        if (query.amountFrom() == null) {
            ps.setNull(index++, java.sql.Types.INTEGER);
        } else {
            ps.setLong(index++, query.amountFrom().toMinor());
        }
        if (query.amountTo() == null) {
            ps.setNull(index++, java.sql.Types.INTEGER);
        } else {
            ps.setLong(index++, query.amountTo().toMinor());
        }
        JdbcSupport.setNullableString(ps, index++,
                query.hasKeyword() ? JdbcSupport.likePattern(query.keyword()) : null);
        return index;
    }

    /**
     * 取要筛选的状态值；集合为空时返回<b>全部</b>状态。
     *
     * <p>关键点：{@code IN (?, ?)} 里的空槽位会被绑成空串，而 {@code status IN ('','')} 是
     * <b>假</b>而不是"忽略"——若把"无筛选"错误地表达为空串，查询会返回零行，且不报任何错。
     * 因此"无筛选"必须显式表达为"包含全部取值"。
     */
    private List<String> statusValues(TxnQuery query) {
        List<String> values = new ArrayList<>();
        for (TxnStatus status : query.statuses()) {
            values.add(status.dbValue());
        }
        if (values.isEmpty()) {
            for (TxnStatus status : TxnStatus.values()) {
                values.add(status.dbValue());
            }
        }
        return values;
    }

    /** 取要筛选的类型值；集合为空时返回全部类型（语义即"不按类型筛选"）。 */
    private List<String> typeValues(TxnQuery query) {
        List<String> values = new ArrayList<>();
        for (TxnType type : query.txnTypes()) {
            values.add(type.dbValue());
        }
        if (values.isEmpty()) {
            for (TxnType type : TxnType.values()) {
                values.add(type.dbValue());
            }
        }
        return values;
    }

    /**
     * 绑定"最多 n 个取值"，不足的槽位填空串。
     *
     * <p>这样 {@code IN (?, ?, ?)} 的参数个数恒定，不必因筛选值多少而改变 SQL 形态；
     * 空串不会匹配任何合法枚举值，多余的槽位天然失效。
     */
    private int bindPadded(PreparedStatement ps, int index, List<String> values, int slots)
            throws SQLException {
        for (int slot = 0; slot < slots; slot++) {
            ps.setString(index++, slot < values.size() ? values.get(slot) : "");
        }
        return index;
    }

    /** 供测试断言：SQL 里的筛选占位符个数（防止"少绑一个参数"这类静默错误）。 */
    static int filterParamCount() {
        return FILTER_PARAM_COUNT;
    }

    private long lastInsertId() {
        String querySql = "SELECT last_insert_rowid()";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql);
             ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) {
                throw new DbException("保存账单后无法取回其编号");
            }
            return rs.getLong(1);
        } catch (SQLException e) {
            throw new DbException(friendly(e, "取回账单编号"), e);
        }
    }

    private static long requireId(Long id) {
        if (id == null) {
            throw new DbException("账单尚未保存，无法修改");
        }
        return id;
    }

    /** 按类型汇总的结果项（金额以"分"表示）。 */
    public record AmountByType(TxnType type, long count, Money total) {
    }

    private static String friendly(SQLException e, String action) {
        String message = e.getMessage() == null ? "" : e.getMessage();
        if (message.contains("财务记录禁止物理删除")) {
            return action + "失败：账单只能作废，不能删除。数据没有被修改。";
        }
        if (message.contains("已作废的账单不可修改")) {
            return action + "失败：这笔账单已作废，请先撤销作废再修改。数据没有被修改。";
        }
        if (message.contains("账单类型与分类类型不一致")) {
            return action + "失败：该分类的收支类型与账单不一致。数据没有被修改。";
        }
        if (message.contains("txn.submit_token")) {
            return action + "失败：这笔账单已经保存过了（重复提交已拦截）。数据没有被修改。";
        }
        if (message.contains("CHECK constraint failed")) {
            return action + "失败：账单信息不符合规定（金额范围、类型与字段组合、时间格式或作废信息）。数据没有被修改。";
        }
        if (message.contains("FOREIGN KEY constraint failed")) {
            return action + "失败：引用的账户、分类或成员不存在。数据没有被修改。";
        }
        return action + "失败：" + message + "。数据没有被修改。";
    }
}
