package com.billing.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.billing.integration.finance.ApprovedFinancePolicy;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * D-11=B 双口径账龄金向量（与正式模块 TradeReceivableAgingServiceTest 同一场景）。
 *
 * <p>正式模块与 p5-modern 无构建依赖，跨模块口径一致性以共享金向量证明：
 * 同一 5 笔未结应收（4 张销售到期=开票+30 天 + 1 笔无到期日期初应收，
 * 含一笔部分收款）在两模块逐桶金额/笔数必须完全一致。
 */
class TradeAgingGoldenVectorTest {

    private static final LocalDate CUTOFF = LocalDate.of(2026, 3, 10);

    private static List<ApprovedFinancePolicy.Receivable> goldenScenario() {
        return List.of(
                // S1 2026-03-01 开票 100.00，部分收款 40.00 → 未结 60.00；到期 2026-03-31 未逾期。
                new ApprovedFinancePolicy.Receivable(1, "CUS-AGE 账龄客户",
                        LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31),
                        new BigDecimal("100.00"), new BigDecimal("60.00")),
                // O1 期初应收 50.00，无到期日，单列不推断。
                new ApprovedFinancePolicy.Receivable(2, "CUS-AGE 账龄客户",
                        LocalDate.of(2026, 2, 20), null,
                        new BigDecimal("50.00"), new BigDecimal("50.00")),
                // S2 2026-02-01 开票 200.00；到期 2026-03-03，逾期 7 天。
                new ApprovedFinancePolicy.Receivable(3, "CUS-AGE 账龄客户",
                        LocalDate.of(2026, 2, 1), LocalDate.of(2026, 3, 3),
                        new BigDecimal("200.00"), new BigDecimal("200.00")),
                // S3 2026-01-01 开票 400.00；到期 2026-01-31，逾期 38 天。
                new ApprovedFinancePolicy.Receivable(4, "CUS-AGE 账龄客户",
                        LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31),
                        new BigDecimal("400.00"), new BigDecimal("400.00")),
                // S4 2025-10-15 开票 800.00；到期 2025-11-14，逾期 116 天。
                new ApprovedFinancePolicy.Receivable(5, "CUS-AGE 账龄客户",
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
    @DisplayName("金向量：正式模块同场景逐桶一致（开票 0-30=110/31-60=200/61-90=400/90+=800）")
    void invoiceGoldenVectorMatchesFormalModule() {
        var result = ApprovedFinancePolicy.receivableAgingDual(goldenScenario(), CUTOFF);
        assertEquals(0, new BigDecimal("1510.00").compareTo(
                result.invoiceAging().totalRemaining()));
        assertEquals(5, result.invoiceAging().openItems());
        var buckets = result.invoiceAging().buckets();
        assertEquals(0, new BigDecimal("110.00").compareTo(bucket(buckets, "0-30 天")));
        assertEquals(2, bucketCount(buckets, "0-30 天"));
        assertEquals(0, new BigDecimal("200.00").compareTo(bucket(buckets, "31-60 天")));
        assertEquals(1, bucketCount(buckets, "31-60 天"));
        assertEquals(0, new BigDecimal("400.00").compareTo(bucket(buckets, "61-90 天")));
        assertEquals(1, bucketCount(buckets, "61-90 天"));
        assertEquals(0, new BigDecimal("800.00").compareTo(bucket(buckets, "90 天以上")));
        assertEquals(1, bucketCount(buckets, "90 天以上"));
        // 缺到期日为全口径共享计数（与正式模块一致）。
        assertEquals(1, result.invoiceAging().missingDueDate());
    }

    @Test
    @DisplayName("金向量：到期逾期逐桶一致（未到期 60/1-30=200/31-60=400/90+=800/无到期日=50）")
    void overdueGoldenVectorMatchesFormalModule() {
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
        assertEquals(1, result.overdueAging().missingDueDate());
        assertEquals(0, new BigDecimal("1510.00").compareTo(
                result.overdueAging().totalRemaining()));
    }
}
