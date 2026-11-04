package com.billing.trade.domain;

import java.time.LocalDate;

/** 业务期间；过账只允许 OPEN 期间。 */
public record BusinessPeriod(
        long id,
        String periodKey,
        LocalDate startDate,
        LocalDate endDate,
        String status) {
}
