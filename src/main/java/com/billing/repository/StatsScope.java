package com.billing.repository;

import java.util.List;

/**
 * <b>统计口径的唯一权威定义</b>（INV-5 的落点，docs/DESIGN.md §8.3）。
 *
 * <h2>为什么需要它</h2>
 * "什么算收入、什么算支出"必须只有一处定义：
 * <ul>
 *   <li>转账是账户之间的移动，<b>不是收入也不是支出</b>（否则银行卡转 5000 到微信，
 *       本月收入与支出会同时虚增 5000）；</li>
 *   <li>「余额调整」是系统为了让账面与实际一致而生成的（{@code exclude_from_stats=1}），
 *       同样不计入收支——否则对一次账就凭空多出一笔"收入"；</li>
 *   <li>作废的账单不计入任何统计。</li>
 * </ul>
 * 只要有一条报表忘了其中任何一条，用户就会看到"总览说支出 3000、报表说 3800"，
 * 而且他没有任何办法判断哪个对。因此口径集中在这里，并由架构测试 {@code T-Arch-10} 强制：
 * <b>每一条聚合金额的 SQL 都必须逐字包含下面某个片段</b>。
 *
 * <h2>为什么这里是"定义"而不是"拼接用的常量"</h2>
 * 最直觉的实现是把这些片段拼进 SQL：{@code "... WHERE " + COUNTED + " AND ..."}。
 * 但本项目有一条安全基线：<b>SQL 字面量必须是完整的常量，不得在运行期拼装</b>
 * （拼接正是 SQL 注入的经典形态，安全扫描会在编译期拦下）。
 * 所以生产 SQL 里保留完整字面量，口径的"唯一性"改由构建期校验保证：
 * 规范写法只在这里写一次，测试逐字比对——口径仍然只有一处定义，
 * 只是把"拼接"换成了"校验"，顺带换来一个额外好处：
 * 报表 SQL 依然可以被全文搜索到完整语句。
 *
 * <p>因此：<b>改动口径只需改本类 + 改测试</b>，而不是满仓库找 {@code exclude_from_stats}。
 */
public final class StatsScope {

    private StatsScope() {
    }

    /** 所有统计查询的数据来源（视图已把分类的参与统计标记与各类显示名拼好）。 */
    public static final String REPORTING_VIEW = "v_txn_detail";

    /** 未作废的账单（列表与统计的共同前提）。 */
    public static final String NORMAL = "status='NORMAL'";

    /** 计入收支统计的账单（收入与支出都适用）；转账天然不满足类型条件，余额调整被排除。 */
    public static final String COUNTED = "status='NORMAL' AND exclude_from_stats=0";

    /** 转账：不计入收支，但计入账户资金变化。 */
    public static final String TRANSFER = "status='NORMAL' AND txn_type='TRANSFER'";

    /** 余额调整：不计入收支，但确实改变了账户余额（账户报表必须看到它）。 */
    public static final String ADJUSTMENT = "status='NORMAL' AND exclude_from_stats=1";

    /** 全部合法口径片段（架构测试据此校验每一条聚合 SQL）。 */
    private static final List<String> CRITERIA = List.of(COUNTED, TRANSFER, ADJUSTMENT);

    /**
     * 某条聚合 SQL 是否带着明确的口径。
     *
     * <p>供架构测试使用：{@code false} 表示这条 SQL 在统计金额时没有说明"哪些账单算数"，
     * 也就是 INV-5 可能已经被破坏。
     */
    public static boolean hasExplicitCriteria(String sqlText) {
        return CRITERIA.stream().anyMatch(sqlText::contains);
    }

    /**
     * 唯一被允许不携带上面片段的情况：账单列表页脚合计。
     *
     * <p>它回答的是"这一屏列出来的账单加起来是多少"，因此<b>刻意</b>包含转账与余额调整——
     * 列的每一行都看得见，合计却把它们排除掉才是错的。它与统计口径是两个问题，
     * 方法名也不同（{@code sumListedByType}）。这里列出来是为了让例外<b>只有一个、且是明写的</b>。
     */
    public static final String LIST_FOOTER_METHOD = "sumListedByType";
}
