package com.billing.intelligence.model;

import com.billing.domain.Money;
import java.util.Objects;
import java.util.Optional;

/**
 * 两个月度金额的对比（summary-v1）。
 *
 * <p>绝对变化总是存在；百分比只在有可比基数时存在——上月没有记录或上月为 0 时，
 * 百分比没有意义，只显示绝对变化（算法规范 §8.2）。百分比为基点（万分之一），
 * 符号与绝对变化一致，向零取整。
 */
public record MonthDelta(Money current, Optional<Money> previous, Money absoluteChange,
                         Optional<Integer> percentBasisPoints) {
    public MonthDelta {
        Objects.requireNonNull(current, "本月金额不能为空");
        previous = Objects.requireNonNull(previous, "上月金额不能为空");
        Objects.requireNonNull(absoluteChange, "绝对变化不能为空");
        percentBasisPoints = Objects.requireNonNull(percentBasisPoints, "百分比不能为空");
    }
}
