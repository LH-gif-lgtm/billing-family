package com.billing.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Objects;

public record SavingsGoal(Long id, long householdId, long ownerMemberId, String name,
        Money target, Money saved, LocalDate targetDate, DataVisibility visibility,
        SavingsGoalStatus status, LocalDateTime createdAt, LocalDateTime updatedAt) {
    public SavingsGoal {
        Objects.requireNonNull(name);
        Objects.requireNonNull(target);
        Objects.requireNonNull(saved);
        Objects.requireNonNull(visibility);
        Objects.requireNonNull(status);
        if (name.isBlank() || name.length() > 60) throw new DomainException("储蓄目标名称不能为空且不能超过 60 个字符");
        target.requirePositive();
        if (saved.isNegative()) throw new DomainException("已储蓄金额不能为负数");
    }
}
