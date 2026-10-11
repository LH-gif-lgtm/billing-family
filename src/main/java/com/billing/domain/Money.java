package com.billing.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.Objects;

/**
 * 金额值对象 —— 全系统唯一的金额类型（INV-4 的落点）。
 *
 * <h2>为什么内部用 long（分）而不是 BigDecimal</h2>
 * 数据库里金额就是整数"分"（docs/DATABASE_DESIGN.md §1），所以：
 * <ul>
 *   <li>内部持有"分"可以做到<b>存取零转换损失</b>：读出来就是它，写回去还是它；</li>
 *   <li>加减与比较变成整数运算，<b>不存在 {@code BigDecimal.equals} 因 scale 不同而误判</b>的问题
 *       （docs/BUSINESS_RULES.md BR-109 明确要求比较走整数分）；</li>
 *   <li>浮点误差在这个类型里"不可能被表达"，而不是"靠纪律避免"。</li>
 * </ul>
 * 对外仍提供 {@link #ofYuan(BigDecimal)} / {@link #toYuan()} / {@link #parse(String)} 与
 * {@link #format()}，因此用户输入解析与界面显示都走十进制语义（这正是"金额用 BigDecimal 处理"
 * 的本意：十进制精确、不碰二进制浮点）。
 *
 * <h2>不可协商的规则</h2>
 * <ul>
 *   <li>金额必须 <b>&gt; 0</b>（方向由收支类型表达，不用负号）——见 {@link #requirePositive()}；</li>
 *   <li>上限 {@link #MAX_MINOR}（¥99,999,999.99），防止溢出与误输入；</li>
 *   <li>最多两位小数，<b>绝不静默四舍五入</b>（1.234 必须报错而不是变成 1.23）；</li>
 *   <li>全系统禁止用 {@code double}/{@code float} 表达金额（由架构测试 T-Arch-01 强制）。</li>
 * </ul>
 */
public final class Money implements Comparable<Money> {

    /** 小数位数。 */
    public static final int SCALE = 2;

    /**
     * 单笔账单金额上限（分）：¥99,999,999.99。
     *
     * <p>与数据库 {@code txn.amount_minor} 的 CHECK 一致（BR-103）。它约束的是"一笔账单"，
     * 用 {@link #requireWithinTxnLimit()} 校验——刻意不在构造时校验，因为账户余额的合法范围
     * 比它大得多（见 {@link #MAX_BALANCE_MINOR}），构造时拒绝会让余额根本无法表示。
     */
    public static final long MAX_TXN_MINOR = 9_999_999_999L;

    /**
     * 账户余额上限（分）：±¥9,999,999,999.99。
     *
     * <p>与数据库 {@code account.balance_minor} 的 CHECK 一致。它是 {@link #ofMinor} 接受的
     * 数值范围（防止溢出与明显异常），比单笔上限高两个数量级，给累计留出余量。
     */
    public static final long MAX_BALANCE_MINOR = 999_999_999_999L;

    /**
     * 账户**初始余额**上限（分）：±¥99,999,999.99。
     *
     * <p>与数据库 {@code account.initial_balance_minor} 的 CHECK 一致。它比
     * {@link #MAX_BALANCE_MINOR} 小两个数量级，两者是**不同的约束**：
     * 余额可以很大（累计结果），但"开户时填的初始余额"不允许那么大。
     *
     * <p>少了这个常量会让 Java 侧校验与数据库约束对不上：初始余额落在两个上限之间时，
     * 界面校验通过、写库才被 CHECK 拒绝，用户看到的是一句含糊的数据库错误。
     */
    public static final long MAX_INITIAL_BALANCE_MINOR = 9_999_999_999L;

    /** 零。 */
    public static final Money ZERO = new Money(0L);

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final long minor;

    private Money(long minor) {
        this.minor = minor;
    }

    // =====================================================================
    // 工厂
    // =====================================================================

    /** 由"分"构造（数据库读取路径使用），校验可表示范围。 */
    public static Money ofMinor(long minor) {
        if (Math.abs(minor) > MAX_BALANCE_MINOR) {
            throw new DomainException("金额超出可表示范围，请检查是否有异常数据");
        }
        return new Money(minor);
    }

    /**
     * 由"元"的十进制值构造。超过两位小数一律报错，<b>不做静默舍入</b>（G-03）。
     */
    public static Money ofYuan(BigDecimal yuan) {
        Objects.requireNonNull(yuan, "金额不能为空");
        if (yuan.scale() > SCALE && yuan.stripTrailingZeros().scale() > SCALE) {
            throw new DomainException(String.format("金额最多两位小数（当前 %s 有 %d 位）",
                    yuan.toPlainString(), yuan.stripTrailingZeros().scale()));
        }
        BigDecimal normalized = yuan.setScale(SCALE, RoundingMode.UNNECESSARY);
        return ofMinor(normalized.multiply(HUNDRED).longValueExact());
    }

    /** 由字符串形式的"元"构造（等同 {@link #parse(String)}）。 */
    public static Money ofYuan(String yuan) {
        return parse(yuan);
    }

    /**
     * 解析用户输入的金额文本。
     *
     * <p>按"尽量接受用户的合理写法、但绝不猜测"的原则处理（G-04）：
     * 允许 {@code ¥} 与 {@code 元} 前后缀、千分位逗号、全角数字与全角句点、前后空白、
     * 会计负数写法 {@code (1234.5)}；无法识别时抛出带原文的提示，而不是给出一个错误的数字。
     */
    public static Money parse(String text) {
        if (text == null) {
            throw new DomainException("请输入金额");
        }
        String cleaned = normalize(text);
        if (cleaned.isEmpty()) {
            throw new DomainException("请输入金额");
        }

        boolean negative = false;
        if (cleaned.startsWith("(") && cleaned.endsWith(")")) {
            negative = true;
            cleaned = cleaned.substring(1, cleaned.length() - 1).strip();
        }
        if (cleaned.startsWith("-") || cleaned.startsWith("+")) {
            negative = cleaned.startsWith("-");
            cleaned = cleaned.substring(1).strip();
        }
        cleaned = cleaned.replace(",", "").strip();
        // 去掉一个符号后仍有符号，说明输入本身是坏的（如 "--1"、"1-2"），不要猜
        if (cleaned.isEmpty() || cleaned.indexOf('-') >= 0 || cleaned.indexOf('+') >= 0) {
            throw new DomainException(String.format("无法识别金额「%s」，请输入数字（例：68、68.5、1,234.56）",
                    text.strip()));
        }

        BigDecimal yuan;
        try {
            yuan = new BigDecimal(cleaned);
        } catch (NumberFormatException e) {
            throw new DomainException(String.format("无法识别金额「%s」，请输入数字（例：68、68.5、1,234.56）", text.strip()));
        }
        Money money = ofYuan(yuan);
        return negative ? money.negate() : money;
    }

    /** 全角转半角、去掉 ¥ / 元 / ￥ 与空白。 */
    private static String normalize(String text) {
        StringBuilder builder = new StringBuilder(text.length());
        for (char ch : text.toCharArray()) {
            char c = ch;
            if (c == '　') {
                c = ' ';
            } else if (c >= '０' && c <= '９') {
                c = (char) ('0' + (c - '０'));
            } else if (c == '．') {
                c = '.';
            } else if (c == '－' || c == '−') {
                c = '-';
            } else if (c == '，') {
                c = ',';
            }
            if (c == '¥' || c == '￥' || c == '元' || c == '$' || c == ' ') {
                continue;
            }
            builder.append(c);
        }
        return builder.toString().toLowerCase(Locale.ROOT).strip();
    }

    // =====================================================================
    // 转换与输出
    // =====================================================================

    /** 转换为"分"。数据库写入路径使用。 */
    public long toMinor() {
        return minor;
    }

    /** 转换为"元"的十进制值（scale=2）。 */
    public BigDecimal toYuan() {
        return BigDecimal.valueOf(minor, SCALE);
    }

    /** 面向界面的格式：{@code ¥1,234.56}；负数为 {@code -¥1,234.56}。 */
    public String format() {
        boolean negative = minor < 0;
        BigDecimal absolute = BigDecimal.valueOf(Math.abs(minor), SCALE);
        String text = String.format(Locale.ROOT, "%,.2f", absolute);
        return negative ? "-¥" + text : "¥" + text;
    }

    /** 不带货币符号的数字形式（用于输入框回填）。 */
    public String toPlainString() {
        return toYuan().toPlainString();
    }

    // =====================================================================
    // 运算
    // =====================================================================

    public Money add(Money other) {
        return ofMinor(Math.addExact(minor, other.minor));
    }

    public Money subtract(Money other) {
        return ofMinor(Math.subtractExact(minor, other.minor));
    }

    public Money negate() {
        return ofMinor(Math.negateExact(minor));
    }

    public Money abs() {
        return minor < 0 ? negate() : this;
    }

    /** 乘以一个整数倍数（如"分摊 3 份"）。 */
    public Money multiply(int factor) {
        return ofMinor(Math.multiplyExact(minor, (long) factor));
    }

    public boolean isZero() {
        return minor == 0;
    }

    public boolean isPositive() {
        return minor > 0;
    }

    public boolean isNegative() {
        return minor < 0;
    }

    /** 同一符号判断（用于"差额方向是否一致"这类比较）。 */
    public boolean hasSameSign(Money other) {
        return Long.signum(minor) == Long.signum(other.minor);
    }

    /** 占比刻度：100% 记为 10000（万分比）。 */
    private static final long SHARE_SCALE = 10_000L;

    /**
     * {@code part} 占 {@code total} 的比例，<b>万分比整数</b>（5000 = 50.00%）。
     *
     * <p>用整数而不是小数：占比要参与"是否超过某个比例"的判断与饼图展示，
     * 浮点会让"恰好一半"变成 0.49999999 而在界面上显示成 49.99%。
     * 刻度常量写在这里而不是在算式里写字面量，是为了让全系统的"×100 / ÷100"
     * 只出现在金额换算处（元↔分），由架构测试 T-Arch-09 守着。
     */
    public static long shareBasisPoints(Money part, Money total) {
        if (total == null || total.minor == 0) {
            return 0L;
        }
        return part.minor * SHARE_SCALE / total.minor;
    }

    /**
     * {@code part} 占 {@code total} 的百分数（四舍五入到整数），仅用于列表与文案显示。
     *
     * <p>刻度的除法只写在本类里：{@code /100} 这类算式出现在别处就会被架构测试当成
     * 散落的金额换算（T-Arch-09）。放在这里的另一个好处是"占比"只有一种算法，
     * 不会出现列表显示 33%、饼图显示 33.3% 这种自相矛盾。
     */
    public static int sharePercent(Money part, Money total) {
        return basisPointsToPercent(shareBasisPoints(part, total));
    }

    /** 万分比 → 百分数（四舍五入到整数）。刻度换算只在本类出现。 */
    public static int basisPointsToPercent(long basisPoints) {
        long perPercent = SHARE_SCALE / 100L;
        return (int) ((basisPoints + perPercent / 2L) / perPercent);
    }

    /** 校验金额必须为正（记账入口使用，BR-101）。 */
    public Money requirePositive() {
        if (minor <= 0) {
            throw new DomainException("金额必须大于 0");
        }
        return this;
    }

    /**
     * 校验单笔金额在上限内（写库前使用，BR-103）。
     *
     * <p>记账入口应同时调用 {@code requirePositive().requireWithinTxnLimit()}，
     * 这样"金额为 0"与"金额过大"给出的是两条不同的、可行动的错误信息。
     */
    public Money requireWithinTxnLimit() {
        if (Math.abs(minor) > MAX_TXN_MINOR) {
            throw new DomainException(String.format("单笔金额不能超过 %s", ofMinor(MAX_TXN_MINOR).format()));
        }
        return this;
    }

    /**
     * 校验金额为负则报错（用于"余额调整方向"等需要非负的场景）。
     */
    public Money requireNonNegative() {
        if (minor < 0) {
            throw new DomainException("金额不能为负数");
        }
        return this;
    }

    /** 校验**初始余额**在它自己的上限内（与 {@code account.initial_balance_minor} 的 CHECK 一致）。 */
    public Money requireWithinInitialBalanceLimit() {
        if (Math.abs(minor) > MAX_INITIAL_BALANCE_MINOR) {
            // 用领域异常而不是 infra.ValidationException：domain 层不依赖其他层（T-Arch-11）
            throw new DomainException("初始余额超出允许范围（最多 ¥99,999,999.99）");
        }
        return this;
    }

    /** 校验余额在上限内（写库前使用）。 */
    public Money requireWithinBalanceLimit() {
        if (Math.abs(minor) > MAX_BALANCE_MINOR) {
            throw new DomainException("账户余额超出允许范围，请检查是否有异常金额的账单");
        }
        return this;
    }

    // =====================================================================
    // 比较与相等
    // =====================================================================

    @Override
    public int compareTo(Money other) {
        return Long.compare(minor, other.minor);
    }

    /** 相等性按"分"判定（不存在 scale 差异导致的误判）。 */
    @Override
    public boolean equals(Object other) {
        return other instanceof Money money && money.minor == minor;
    }

    @Override
    public int hashCode() {
        return Long.hashCode(minor);
    }

    @Override
    public String toString() {
        return format();
    }
}
