package com.billing.infra;

import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 错误编号分配器（形如 {@code BILL-2026-000183}）。
 *
 * <p>编号的价值在于闭环：用户报错时说出编号，支持人员能在 {@code logs/error.log} 与数据库
 * 审计表里检索到这一次失败的完整上下文（见 docs/DESIGN.md §15.4）。
 *
 * <h2>为什么序号持久化是"尽力而为"</h2>
 * 序号保存在 {@code app_setting} 的 {@code error.seq.<年份>} 中，用于避免跨重启重复编号。
 * 但<b>写序号绝不能成为失败路径上的新依赖</b>：错误恰恰常发生在数据库不可用时，若那时
 * 还要求"写序号成功才能报错"，就会把"报一个错"变成"再炸一次"。
 * 因此这里的策略是：
 * <ol>
 *   <li>编号在内存中分配（{@link AtomicLong}），<b>永远能拿到</b>；</li>
 *   <li>随后尽力把高水位写回数据库，失败只记 WARN 并忽略；</li>
 *   <li>极端情况下（数据库长时间不可用后重启）可能出现编号重复，代价仅为"同一编号对应多条日志"，
 *       远小于"报错本身也失败"的代价。</li>
 * </ol>
 */
public final class ErrorCodes {

    private static final Logger log = LoggerFactory.getLogger(ErrorCodes.class);

    /** 编号前缀（全局统一使用 BILL；模块信息记录在审计表的 action/target_type 中）。 */
    private static final String PREFIX = "BILL";

    /** 序号位数。 */
    private static final int DIGITS = 6;

    /** 读写 "{@code error.seq.<年份>}" 的持久化接口（由设置服务实现，避免环依赖）。 */
    public interface SequenceStore {

        /** 读取指定年份已分配到的最大序号；未记录时返回 0。 */
        long loadSequence(int year);

        /** 记录高水位（尽力而为，失败可抛异常由调用方忽略并记日志）。 */
        void saveSequence(int year, long value);
    }

    private final SequenceStore store;
    private final AtomicLong sequence = new AtomicLong(-1L);
    private volatile int loadedYear = -1;

    public ErrorCodes(SequenceStore store) {
        this.store = store;
    }

    /** 分配一个新编号，如 {@code BILL-2026-000183}。 */
    public String next() {
        int year = LocalDate.now().getYear();
        ensureLoaded(year);
        long value = sequence.incrementAndGet();
        persistQuietly(year, value);
        return format(year, value);
    }

    /** 仅格式化，不分配（用于日志中回显已分配的编号）。 */
    public static String format(int year, long value) {
        return String.format("%s-%d-%0" + DIGITS + "d", PREFIX, year, value);
    }

    private void ensureLoaded(int year) {
        if (loadedYear == year) {
            return;
        }
        synchronized (this) {
            if (loadedYear == year) {
                return;
            }
            long fromStore = 0L;
            try {
                fromStore = store.loadSequence(year);
            } catch (RuntimeException e) {
                log.warn("读取错误编号序号失败，本次从 0 开始（不影响报错）：{}", e.getMessage());
            }
            sequence.set(Math.max(0L, fromStore));
            loadedYear = year;
        }
    }

    private void persistQuietly(int year, long value) {
        try {
            store.saveSequence(year, value);
        } catch (RuntimeException e) {
            log.warn("记录错误编号序号失败（不影响报错）：{}", e.getMessage());
        }
    }
}
