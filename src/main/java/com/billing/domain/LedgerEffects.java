package com.billing.domain;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 余额效应的推导 —— 全系统唯一允许改变账户余额的依据（INV-1 / INV-2 的代码落点）。
 *
 * <p>三种类型的影响：
 * <pre>
 *   收入   → [(账户, +金额)]
 *   支出   → [(账户, −金额)]
 *   转账   → [(转出账户, −金额), (转入账户, +金额)]   ← 总和恒为 0
 * </pre>
 *
 * <p><b>作废账单的效应为空</b>：这让"作废"与"从未记账"在余额上完全等价；而作废动作本身通过
 * 取反旧效应实现（{@link #reversed}），因此不可能出现"已作废但余额没回退"。
 *
 * <p><b>转账只有一行记录</b>（{@code account_id} 转出、{@code target_account_id} 转入，
 * 见 docs/V1_FROZEN_SPEC.md §2.3），两个方向的影响由同一个方法一次产出，
 * 所以"半笔转账"在数据模型与代码路径上都无法表达。
 *
 * <p>本实现必须与数据库视图 {@code v_account_ledger_balance} 的 CASE 分支语义一致，
 * 二者的一致性由 {@code LedgerViewEquivalenceTest} 断言。
 */
public final class LedgerEffects {

    private LedgerEffects() {
    }

    /** 一笔账单对余额的全部影响；作废账单返回空列表。 */
    public static List<BalanceEffect> effects(Txn txn) {
        Objects.requireNonNull(txn, "账单不能为空");
        if (txn.status() == TxnStatus.VOID) {
            return List.of();
        }
        long amount = txn.amountMinor().toMinor();
        return switch (txn.txnType()) {
            case INCOME -> List.of(new BalanceEffect(txn.accountId(), amount));
            case EXPENSE -> List.of(new BalanceEffect(txn.accountId(), -amount));
            case TRANSFER -> List.of(
                    new BalanceEffect(txn.accountId(), -amount),
                    new BalanceEffect(txn.requireTargetAccountId(), amount));
        };
    }

    /** 取反：作废账单时应用（BR-310）。 */
    public static List<BalanceEffect> reversed(Txn txn) {
        return effects(txn).stream().map(BalanceEffect::negated).toList();
    }

    /**
     * 修改账单的差值效应（BR-306）：{@code effects(新) − effects(旧)}。
     *
     * <p>一个方法同时覆盖四种修改：改金额、换账户、改类型、转账方向互换——它们都只是
     * "旧效应集合"与"新效应集合"的差异。若在各处分别处理，很容易漏掉"换了账户却只在新账户上
     * 应用了效应"这类错误，而差值算法让这类错误无法表达。
     */
    public static List<BalanceEffect> difference(Txn before, Txn after) {
        Map<Long, Long> deltas = new LinkedHashMap<>();
        for (BalanceEffect effect : effects(before)) {
            deltas.merge(effect.accountId(), -effect.deltaMinor(), Long::sum);
        }
        for (BalanceEffect effect : effects(after)) {
            deltas.merge(effect.accountId(), effect.deltaMinor(), Long::sum);
        }
        return toEffects(deltas);
    }

    /** 按账户合并（同一账户出现多次时求和）。 */
    public static List<BalanceEffect> merge(List<BalanceEffect> effects) {
        Map<Long, Long> merged = new LinkedHashMap<>();
        for (BalanceEffect effect : effects) {
            merged.merge(effect.accountId(), effect.deltaMinor(), Long::sum);
        }
        return toEffects(merged);
    }

    /** 效应总和：转账、以及"新建后作废"这类成对操作必须恒为 0。 */
    public static long total(List<BalanceEffect> effects) {
        long sum = 0;
        for (BalanceEffect effect : effects) {
            sum = Math.addExact(sum, effect.deltaMinor());
        }
        return sum;
    }

    /** 取出受影响账户的 id 集合（用于批量加载账户做校验或展示）。 */
    public static List<Long> affectedAccountIds(List<BalanceEffect> effects) {
        return effects.stream().map(BalanceEffect::accountId).distinct().toList();
    }

    private static List<BalanceEffect> toEffects(Map<Long, Long> deltas) {
        return deltas.entrySet().stream()
                .filter(entry -> entry.getValue() != 0L)
                .map(entry -> new BalanceEffect(entry.getKey(), entry.getValue()))
                .toList();
    }
}
