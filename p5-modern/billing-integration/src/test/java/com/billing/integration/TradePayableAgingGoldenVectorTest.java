package com.billing.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.billing.integration.finance.ApprovedFinancePolicy;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * D-11=B 到期逾期口径（应付对称）金向量（与正式模块 TradePayableAgingServiceTest 同一场景）。
 *
 * <p>正式模块与 p5-modern 无构建依赖，跨模块口径一致性以共享金向量证明：
 * 同一 5 笔未结应付（期初 50.00 无到期日 + 4 张采购到期=记账+30 天，含部分付款）
 * 的到期逾期半边必须与 {@code ApprovedFinancePolicy.receivableAgingDual}
 * 的 overdueAging 逐桶相等。
 */
class TradePayableAgingGoldenVectorTest {

    private static final LocalDate CUTOFF = LocalDate.of(2026, 3, 10);

    private static List<ApprovedFinancePolicy.Receivable> goldenScenario() {
        return List.of(
                // P1 2026-03-01 记账 100.00，部分付款 40.00 → 未结 60.00；到期 2026-03-31 未逾期。
                new ApprovedFinancePolicy.Receivable(1, "SUP-A 应付供应商A",
                        LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31),
                        new BigDecimal("100.00"), new BigDecimal("60.00")),
                // O1 期初应付 50.00，无到期日，单列不推断。
                new ApprovedFinancePolicy.Receivable(2, "SUP-A 应付供应商A",
                        LocalDate.of(2026, 2, 20), null,
                        new BigDecimal("50.00"), new BigDecimal("50.00")),
                // P2 2026-02-01 记账 200.00；到期 2026-03-03，逾期 7 天。
                new ApprovedFinancePolicy.Receivable(3, "SUP-B 应付供应商B",
                        LocalDate.of(2026, 2, 1), LocalDate.of(2026, 3, 3),
                        new BigDecimal("200.00"), new BigDecimal("200.00")),
                // P3 2026-01-01 记账 400.00；到期 2026-01-31，逾期 38 天。
                new ApprovedFinancePolicy.Receivable(4, "SUP-C 应付供应商C",
                        LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31),
                        new BigDecimal("400.00"), new BigDecimal("400.00")),
                // P4 2025-10-15 记账 800.00；到期 2025-11-14，逾期 116 天。
                new ApprovedFinancePolicy.Receivable(5, "SUP-D 应付供应商D",
                        LocalDate.of(2025, 10, 15), LocalDate.of(2025, 11, 14),
                        new BigDecimal("800.00"), new BigDecimal("800.00")));
    }

    private static BigDecimal bucket(List<ApprovedFinancePolicy.AgingBucket> buckets,
                                     String label) {
        return buckets.stream().filter(row -> row.label().equals(label))
                .findFirst().orElseThrow().amount();
    }

    private static int bucketCount(List<ApprovedFinancePolicy.AgingBucket> buckets,
                                   String label) {
        return buckets.stream().filter(row -> row.label().equals(label))
                .findFirst().orElseThrow().count();
    }

    @Test
    @DisplayName("应付逾期金向量：与已批政策 overdueAging 半边逐桶一致（60/200/400/0/800/50）")
    void payableOverdueGoldenVectorMatchesFormalModule() {
        var result = ApprovedFinancePolicy.receivableAgingDual(goldenScenario(), CUTOFF);
        var buckets = result.overdueAging().buckets();
        assertEquals(0, new BigDecimal("60.00").compareTo(bucket(buckets, "未到期")));
        assertEquals(1, bucketCount(buckets, "未到期"));
        assertEquals(0, new BigDecimal("200.00").compareTo(bucket(buckets, "逾期 1-30 天")));
        assertEquals(1, bucketCount(buckets, "逾期 1-30 天"));
        assertEquals(0, new BigDecimal("400.00").compareTo(bucket(buckets, "逾期 31-60 天")));
        assertEquals(1, bucketCount(buckets, "逾期 31-60 天"));
        assertEquals(0, new BigDecimal("0.00").compareTo(bucket(buckets, "逾期 61-90 天")));
        assertEquals(0, new BigDecimal("800.00").compareTo(bucket(buckets, "逾期 90 天以上")));
        assertEquals(1, bucketCount(buckets, "逾期 90 天以上"));
        assertEquals(0, new BigDecimal("50.00").compareTo(bucket(buckets, "无到期日")));
        assertEquals(0, new BigDecimal("1510.00").compareTo(
                result.overdueAging().totalRemaining()));
        assertEquals(1, result.overdueAging().missingDueDate());
    }
}
