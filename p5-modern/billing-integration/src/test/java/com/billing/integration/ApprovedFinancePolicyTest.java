package com.billing.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.integration.finance.ApprovedFinancePolicy;
import com.billing.integration.finance.ApprovedFinancePolicy.AgingBucket;
import com.billing.integration.finance.ApprovedFinancePolicy.AverageMethod;
import com.billing.integration.finance.ApprovedFinancePolicy.CostBasis;
import com.billing.integration.finance.ApprovedFinancePolicy.CostMovement;
import com.billing.integration.finance.ApprovedFinancePolicy.DualAgingResult;
import com.billing.integration.finance.ApprovedFinancePolicy.InventoryValuation;
import com.billing.integration.finance.ApprovedFinancePolicy.Movement;
import com.billing.integration.finance.ApprovedFinancePolicy.MovementType;
import com.billing.integration.finance.ApprovedFinancePolicy.PeriodType;
import com.billing.integration.finance.ApprovedFinancePolicy.Receivable;
import com.billing.integration.finance.ApprovedFinancePolicy.ReceivableActivity;
import com.billing.integration.finance.ApprovedFinancePolicy.ReturnKind;
import com.billing.integration.finance.ApprovedFinancePolicy.SalesComponents;
import com.billing.integration.finance.FinanceMetrics.CostEntry;
import com.billing.integration.finance.FinanceMetrics.CostType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * D-08=A、D-09=A、D-10=A、D-11=B 的隔离实现回归。
 * 这些测试只证明隔离契约与数字案例；正式会计适用性仍未验证。
 */
class ApprovedFinancePolicyTest {
    private static final LocalDate JAN31 = LocalDate.of(2026, 1, 31);
    private static final LocalDate FEB02 = LocalDate.of(2026, 2, 2);
    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2);

    @Test
    void metadataMarksApprovedIsolatedNotFormalAccounting() {
        var meta = ApprovedFinancePolicy.metadata();
        assertEquals("D-08=A; D-09=A; D-10=A; D-11=B (invoice aging + due-date overdue dual basis)",
                meta.decision());
        assertEquals(ApprovedFinancePolicy.Status.APPROVED_ISOLATED, meta.status());
        assertFalse(meta.status() == ApprovedFinancePolicy.Status.FORMAL_ACCOUNTING_PENDING);
        assertTrue(meta.note().contains("formal accounting applicability is pending"));
    }

    @Test
    void d08CrossPeriodReturnReversesInReturnPostingPeriod() {
        var entries = List.of(
                new CostEntry("SALE-1", "SKU-1", 4, new BigDecimal("10.00"), CostType.SALE, JAN31),
                new CostEntry("RETURN-1", "SKU-1", 1, new BigDecimal("10.00"), CostType.RETURN, FEB02));
        var january = ApprovedFinancePolicy.salesCostByPostingPeriod(
                entries, LocalDate.of(2026, 1, 1), JAN31);
        var february = ApprovedFinancePolicy.salesCostByPostingPeriod(
                entries, LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28));
        assertEquals(0, new BigDecimal("40.00").compareTo(january.salesCost()));
        assertEquals(0, new BigDecimal("-10.00").compareTo(february.salesCost()));
        assertEquals(1, february.returnedQuantity());
        assertEquals(ApprovedFinancePolicy.Status.APPROVED_ISOLATED, january.status());
    }

    @Test
    void d08DetailedSplitsReturnKindsAndUsesOriginalOutboundCost() {
        var movements = List.of(
                sale("SALE-1", "1", "SKU-1", 4, "10.00", JAN31),
                returned("RET-1", "1", "SKU-1", 1, "10.00", "12.00", ReturnKind.NORMAL_RESALABLE, FEB02),
                returned("RET-2", "1", "SKU-1", 1, "10.00", "12.00", ReturnKind.INSPECTION, LocalDate.of(2026, 2, 3)),
                returned("RET-3", "1", "SKU-1", 1, "10.00", "12.00", ReturnKind.SCRAP, LocalDate.of(2026, 2, 4)));
        var january = ApprovedFinancePolicy.salesCostDetailed(
                movements, LocalDate.of(2026, 1, 1), JAN31);
        var february = ApprovedFinancePolicy.salesCostDetailed(
                movements, LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28));
        assertEquals(0, new BigDecimal("40.00").compareTo(january.salesCost()));
        assertEquals(0, new BigDecimal("-30.00").compareTo(february.salesCost()));
        assertEquals(0, new BigDecimal("10.00").compareTo(february.returnCostByKind().get("正常可售")));
        assertEquals(0, new BigDecimal("10.00").compareTo(february.returnCostByKind().get("待检")));
        assertEquals(0, new BigDecimal("10.00").compareTo(february.returnCostByKind().get("报损")));
    }

    @Test
    void d08DetailedCrossYearReturnStaysInReturnYearMonth() {
        var sale = sale("SALE-Y", "1", "SKU-1", 4, "10.00", LocalDate.of(2025, 12, 31));
        var ret = returned("RET-Y", "1", "SKU-1", 1, "10.00", "10.00",
                ReturnKind.NORMAL_RESALABLE, LocalDate.of(2026, 1, 2));
        var december = ApprovedFinancePolicy.salesCostDetailed(List.of(sale, ret),
                LocalDate.of(2025, 12, 1), LocalDate.of(2025, 12, 31));
        var january = ApprovedFinancePolicy.salesCostDetailed(List.of(sale, ret),
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));
        assertEquals(0, new BigDecimal("40.00").compareTo(december.salesCost()));
        assertEquals(0, new BigDecimal("-10.00").compareTo(january.salesCost()));
    }

    @Test
    void d08DetailedRejectsClosedPeriodOrdinaryReturn() {
        var sale = sale("SALE-C", "1", "SKU-1", 4, "10.00", JAN31);
        var ret = closedReturn("RET-C", "1", "SKU-1", 1, "10.00", FEB02);
        assertThrows(ApprovedFinancePolicy.ClosedPeriodException.class,
                () -> ApprovedFinancePolicy.salesCostDetailed(List.of(sale, ret),
                        LocalDate.of(2026, 1, 1), LocalDate.of(2026, 2, 28)));
    }

    @Test
    void d08DetailedRejectsDuplicateReturnAndMissingLinks() {
        var sale = sale("SALE-D", "1", "SKU-1", 4, "10.00", JAN31);
        var ret = returned("RET-D", "1", "SKU-1", 1, "10.00", "10.00",
                ReturnKind.NORMAL_RESALABLE, FEB02);
        assertThrows(ApprovedFinancePolicy.DuplicateCostMovementException.class,
                () -> ApprovedFinancePolicy.salesCostDetailed(List.of(sale, ret, ret),
                        LocalDate.of(2026, 1, 1), LocalDate.of(2026, 2, 28)));
        assertThrows(IllegalArgumentException.class,
                () -> new CostMovement("RET-E", "1", "SKU-1", 1, new BigDecimal("10.00"),
                        new BigDecimal("10.00"), null, CostType.RETURN, ReturnKind.NORMAL_RESALABLE,
                        CostBasis.MOVING_AVERAGE, FEB02, "OUT-R", "V-R", "", "OUT-1", false, false));
        assertThrows(IllegalArgumentException.class,
                () -> new CostMovement("RET-F", "1", "SKU-1", 1, new BigDecimal("12.00"),
                        new BigDecimal("10.00"), new BigDecimal("12.00"), CostType.RETURN,
                        ReturnKind.NORMAL_RESALABLE, CostBasis.MOVING_AVERAGE, FEB02,
                        "OUT-R", "V-R", "SALE-D", "OUT-1", false, false));
    }

    @Test
    void d08DetailedRejectsMajorCorrection() {
        var sale = sale("SALE-M", "1", "SKU-1", 4, "10.00", JAN31);
        var correction = new CostMovement("RET-M", "1", "SKU-1", 1, new BigDecimal("10.00"),
                new BigDecimal("10.00"), null, CostType.RETURN, ReturnKind.NORMAL_RESALABLE,
                CostBasis.MOVING_AVERAGE, FEB02, "OUT-R", "V-R", "SALE-M", "OUT-1", false, true);
        assertThrows(UnsupportedOperationException.class,
                () -> ApprovedFinancePolicy.salesCostDetailed(List.of(sale, correction),
                        LocalDate.of(2026, 1, 1), LocalDate.of(2026, 2, 28)));
    }

    @Test
    void d09NetSalesExcludesTaxAndFreightStaysSeparate() {
        var components = List.of(new SalesComponents(
                new BigDecimal("1000.00"), new BigDecimal("50.00"), new BigDecimal("100.00"),
                new BigDecimal("130.00"), new BigDecimal("20.00")));
        var result = ApprovedFinancePolicy.grossProfit(components, new BigDecimal("600.00"));
        assertEquals(0, new BigDecimal("850.00").compareTo(result.netSales()));
        assertEquals(0, new BigDecimal("250.00").compareTo(result.grossProfit()));
        assertEquals(0, new BigDecimal("20.00").compareTo(result.freightExpense()));
        assertEquals(0, new BigDecimal("130.00").compareTo(result.taxExcluded()));
        assertEquals(0, new BigDecimal("230.00").compareTo(result.operatingContribution()));
        assertEquals(ApprovedFinancePolicy.Status.APPROVED_ISOLATED, result.status());
        assertTrue(result.note().contains("freight is a separate expense"));
    }

    @Test
    void d09AggregatesMultipleSalesComponents() {
        var components = List.of(
                new SalesComponents(new BigDecimal("600.00"), new BigDecimal("10.00"),
                        new BigDecimal("0.00"), new BigDecimal("78.00"), new BigDecimal("5.00")),
                new SalesComponents(new BigDecimal("400.00"), new BigDecimal("40.00"),
                        new BigDecimal("100.00"), new BigDecimal("52.00"), new BigDecimal("15.00")));
        var result = ApprovedFinancePolicy.grossProfit(components, new BigDecimal("600.00"));
        assertEquals(0, new BigDecimal("850.00").compareTo(result.netSales()));
        assertEquals(0, new BigDecimal("250.00").compareTo(result.grossProfit()));
        assertEquals(0, new BigDecimal("20.00").compareTo(result.freightExpense()));
    }

    @Test
    void d09DiscountAndReturnAreNotDoubleDeducted() {
        var components = List.of(new SalesComponents(new BigDecimal("1000.00"),
                new BigDecimal("50.00"), new BigDecimal("100.00"), BigDecimal.ZERO, BigDecimal.ZERO));
        var result = ApprovedFinancePolicy.grossProfit(components, new BigDecimal("600.00"));
        assertEquals(0, new BigDecimal("850.00").compareTo(result.netSales()));
        assertEquals(0, new BigDecimal("250.00").compareTo(result.grossProfit()));
    }

    @Test
    void d09PurchaseFreightDisclosedButNotDoubleDeducted() {
        var components = List.of(new SalesComponents(new BigDecimal("1000.00"),
                new BigDecimal("50.00"), new BigDecimal("100.00"), new BigDecimal("130.00"),
                new BigDecimal("20.00")));
        var result = ApprovedFinancePolicy.grossProfit(components, new BigDecimal("600.00"),
                new BigDecimal("20.00"), true);
        assertEquals(0, new BigDecimal("250.00").compareTo(result.grossProfit()));
        assertEquals(0, new BigDecimal("20.00").compareTo(result.purchaseFreightInCost()));
        assertEquals(0, new BigDecimal("230.00").compareTo(result.operatingContribution()));
    }

    @Test
    void d09CostPermissionDeniedDoesNotExposeCostOrProfit() {
        var components = List.of(new SalesComponents(new BigDecimal("100.00"),
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO));
        assertThrows(ApprovedFinancePolicy.CostAccessDeniedException.class,
                () -> ApprovedFinancePolicy.grossProfit(components, new BigDecimal("60.00"),
                        BigDecimal.ZERO, false));
    }

    @Test
    void d10OpeningClosingAverageAndExplicitPeriod() {
        var byDays = ApprovedFinancePolicy.inventoryTurnover(new BigDecimal("1200.00"),
                new BigDecimal("100.00"), new BigDecimal("300.00"), 365);
        var byDates = ApprovedFinancePolicy.inventoryTurnover(new BigDecimal("1200.00"),
                new BigDecimal("100.00"), new BigDecimal("300.00"),
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31));
        assertEquals(0, new BigDecimal("200.00").compareTo(byDays.averageInventory()));
        assertEquals(0, new BigDecimal("6.0000").compareTo(byDays.turnover()));
        assertEquals(0, new BigDecimal("60.83").compareTo(byDays.daysInPeriod()));
        assertEquals(0, byDays.turnover().compareTo(byDates.turnover()),
                "2026-01-01..2026-12-31 inclusive is 365 days");
        assertEquals(ApprovedFinancePolicy.Status.APPROVED_ISOLATED, byDays.status());
    }

    @Test
    void d10PolicySupportsMonthQuarterYearAndExcludesTransit() {
        var valuation = new InventoryValuation(new BigDecimal("100.00"), new BigDecimal("300.00"),
                new BigDecimal("50.00"), CostBasis.MOVING_AVERAGE, true);
        var month = ApprovedFinancePolicy.inventoryTurnoverPolicy(new BigDecimal("100.00"), valuation,
                PeriodType.MONTH, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31),
                CostBasis.MOVING_AVERAGE, AverageMethod.OPENING_CLOSING);
        var quarter = ApprovedFinancePolicy.inventoryTurnoverPolicy(new BigDecimal("300.00"), valuation,
                PeriodType.QUARTER, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 31),
                CostBasis.MOVING_AVERAGE, AverageMethod.OPENING_CLOSING);
        var year = ApprovedFinancePolicy.inventoryTurnoverPolicy(new BigDecimal("1200.00"), valuation,
                PeriodType.YEAR, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31),
                CostBasis.MOVING_AVERAGE, AverageMethod.OPENING_CLOSING);
        assertEquals(0, new BigDecimal("200.00").compareTo(month.averageInventory()));
        assertEquals(0, new BigDecimal("0.5000").compareTo(month.turnover()));
        assertEquals(0, new BigDecimal("62.00").compareTo(month.daysInPeriod()));
        assertEquals(0, new BigDecimal("1.5000").compareTo(quarter.turnover()));
        assertEquals(0, new BigDecimal("60.00").compareTo(quarter.daysInPeriod()));
        assertEquals(0, new BigDecimal("6.0000").compareTo(year.turnover()));
        assertEquals(0, new BigDecimal("60.83").compareTo(year.daysInPeriod()));
        assertTrue(year.note().contains("transferInTransit=50.00 is excluded"));
    }

    @Test
    void d10UndefinedWhenAverageZeroOrUnreliable() {
        var zero = new InventoryValuation(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                CostBasis.FIFO, true);
        var zeroResult = ApprovedFinancePolicy.inventoryTurnoverPolicy(new BigDecimal("100.00"), zero,
                PeriodType.MONTH, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31),
                CostBasis.FIFO, AverageMethod.OPENING_CLOSING);
        assertFalse(zeroResult.defined());
        assertEquals("AVERAGE_INVENTORY_ZERO", zeroResult.reason());
        assertNull(zeroResult.turnover());
        assertNull(zeroResult.daysInPeriod());

        var unreliable = new InventoryValuation(new BigDecimal("100.00"), new BigDecimal("300.00"),
                BigDecimal.ZERO, CostBasis.FIFO, false);
        var unreliableResult = ApprovedFinancePolicy.inventoryTurnoverPolicy(new BigDecimal("100.00"),
                unreliable, PeriodType.MONTH, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31),
                CostBasis.FIFO, AverageMethod.OPENING_CLOSING);
        assertFalse(unreliableResult.defined());
        assertEquals("DATA_INSUFFICIENT", unreliableResult.reason());
        assertNull(unreliableResult.turnover());
    }

    @Test
    void d10RejectsBasisMismatchAndDailyWeighted() {
        var valuation = new InventoryValuation(new BigDecimal("100.00"), new BigDecimal("300.00"),
                BigDecimal.ZERO, CostBasis.MOVING_AVERAGE, true);
        assertThrows(IllegalArgumentException.class,
                () -> ApprovedFinancePolicy.inventoryTurnoverPolicy(new BigDecimal("100.00"), valuation,
                        PeriodType.MONTH, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31),
                        CostBasis.FIFO, AverageMethod.OPENING_CLOSING));
        assertThrows(UnsupportedOperationException.class,
                () -> ApprovedFinancePolicy.inventoryTurnoverPolicy(new BigDecimal("100.00"), valuation,
                        PeriodType.MONTH, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31),
                        CostBasis.MOVING_AVERAGE, AverageMethod.DAILY_WEIGHTED));
    }

    @Test
    void d11DualBasisSeparatesInvoiceAgingAndOverdueAging() {
        var cutoff = LocalDate.of(2026, 4, 15);
        var items = List.of(
                new Receivable(1, "客户甲", LocalDate.of(2026, 1, 15),
                        LocalDate.of(2026, 3, 15), new BigDecimal("100.00"), new BigDecimal("100.00")),
                new Receivable(2, "客户乙", LocalDate.of(2026, 2, 1),
                        LocalDate.of(2026, 5, 1), new BigDecimal("50.00"), new BigDecimal("50.00")),
                new Receivable(3, "客户丙", LocalDate.of(2026, 1, 10),
                        null, new BigDecimal("30.00"), new BigDecimal("30.00")),
                new Receivable(4, "客户丁", LocalDate.of(2026, 1, 1),
                        LocalDate.of(2026, 2, 1), new BigDecimal("20.00"), BigDecimal.ZERO));
        DualAgingResult result = ApprovedFinancePolicy.receivableAgingDual(items, cutoff);

        assertEquals(0, new BigDecimal("180.00").compareTo(result.invoiceAging().totalRemaining()));
        assertEquals(3, result.invoiceAging().openItems());
        assertEquals(1, result.invoiceAging().missingDueDate());
        assertEquals(0, new BigDecimal("150.00").compareTo(bucket(result.invoiceAging().buckets(), "61-90 天")),
                "90 days and 73 days both fall in 61-90");
        assertEquals(0, new BigDecimal("30.00").compareTo(bucket(result.invoiceAging().buckets(), "90 天以上")));

        assertEquals(0, new BigDecimal("100.00").compareTo(bucket(result.overdueAging().buckets(), "逾期 31-60 天")),
                "due 2026-03-15 is 31 days overdue");
        assertEquals(0, new BigDecimal("50.00").compareTo(bucket(result.overdueAging().buckets(), "未到期")));
        assertEquals(0, new BigDecimal("30.00").compareTo(bucket(result.overdueAging().buckets(), "无到期日")),
                "missing dueDate is shown separately, never inferred");
        assertEquals(0, result.overdueAging().buckets().stream()
                .filter(item -> item.label().contains("坏账")).count());
        assertTrue(result.note().contains("dual basis"));
        assertEquals(ApprovedFinancePolicy.Status.APPROVED_ISOLATED, result.status());
    }

    @Test
    void d11DueTodayIsNotOverdue() {
        var cutoff = LocalDate.of(2026, 4, 15);
        var items = List.of(new Receivable(1, "客户甲", LocalDate.of(2026, 3, 16),
                cutoff, new BigDecimal("10.00"), new BigDecimal("10.00")));
        var result = ApprovedFinancePolicy.receivableAgingDual(items, cutoff);
        assertEquals(0, new BigDecimal("10.00").compareTo(
                bucket(result.overdueAging().buckets(), "未到期")));
        assertEquals(0, BigDecimal.ZERO.compareTo(
                bucket(result.overdueAging().buckets(), "逾期 1-30 天")));
    }

    @Test
    void d11RejectsInvoiceAfterCutoff() {
        var cutoff = LocalDate.of(2026, 4, 15);
        var items = List.of(new Receivable(1, "客户甲", LocalDate.of(2026, 4, 16),
                null, new BigDecimal("10.00"), new BigDecimal("10.00")));
        assertThrows(IllegalArgumentException.class,
                () -> ApprovedFinancePolicy.receivableAgingDual(items, cutoff));
    }

    @Test
    void d11ActivityCoversPartialPaymentsMultipleAllocationsCreditsAndRefunds() {
        var activity = new ReceivableActivity(10, "客户甲", LocalDate.of(2026, 1, 15),
                LocalDate.of(2026, 3, 15), new BigDecimal("100.00"), List.of(
                new Movement("PAY-1", MovementType.PARTIAL_PAYMENT, new BigDecimal("20.00")),
                new Movement("ALLOC-1", MovementType.ALLOCATION, new BigDecimal("30.00")),
                new Movement("ALLOC-2", MovementType.ALLOCATION, new BigDecimal("10.00")),
                new Movement("CREDIT-1", MovementType.CREDIT_NOTE, new BigDecimal("5.00")),
                new Movement("REFUND-1", MovementType.REFUND, new BigDecimal("5.00"))));
        assertEquals(0, new BigDecimal("40.00").compareTo(activity.remaining()));
        var result = ApprovedFinancePolicy.receivableAgingDualFromActivity(
                List.of(activity), LocalDate.of(2026, 4, 15));
        assertEquals(0, new BigDecimal("40.00").compareTo(
                bucket(result.invoiceAging().buckets(), "61-90 天")));
        assertEquals(0, new BigDecimal("40.00").compareTo(
                bucket(result.overdueAging().buckets(), "逾期 31-60 天")));
    }

    @Test
    void d11ActivityRejectsDuplicateMovementAndNegativeBalance() {
        assertThrows(IllegalArgumentException.class, () -> {
            var duplicate = new ReceivableActivity(11, "客户甲", LocalDate.of(2026, 1, 15),
                    null, new BigDecimal("100.00"), List.of(
                    new Movement("DUP", MovementType.ALLOCATION, new BigDecimal("30.00")),
                    new Movement("DUP", MovementType.ALLOCATION, new BigDecimal("30.00"))));
            ApprovedFinancePolicy.receivableAgingDualFromActivity(
                    List.of(duplicate), LocalDate.of(2026, 4, 15));
        });

        var negative = new ReceivableActivity(12, "客户乙", LocalDate.of(2026, 1, 15),
                null, new BigDecimal("100.00"), List.of(
                new Movement("PAY", MovementType.PARTIAL_PAYMENT, new BigDecimal("120.00"))));
        assertThrows(IllegalArgumentException.class, negative::remaining);
    }

    @Test
    void d11CrossYearAndBucketBoundaries() {
        var cutoff = LocalDate.of(2026, 1, 15);
        var items = List.of(
                new Receivable(1, "30天", LocalDate.of(2025, 12, 16), null, new BigDecimal("10.00"), new BigDecimal("10.00")),
                new Receivable(2, "31天", LocalDate.of(2025, 12, 15), null, new BigDecimal("10.00"), new BigDecimal("10.00")),
                new Receivable(3, "60天", LocalDate.of(2025, 11, 16), null, new BigDecimal("10.00"), new BigDecimal("10.00")),
                new Receivable(4, "61天", LocalDate.of(2025, 11, 15), null, new BigDecimal("10.00"), new BigDecimal("10.00")),
                new Receivable(5, "90天", LocalDate.of(2025, 10, 17), null, new BigDecimal("10.00"), new BigDecimal("10.00")),
                new Receivable(6, "91天", LocalDate.of(2025, 10, 16), null, new BigDecimal("10.00"), new BigDecimal("10.00")));
        var result = ApprovedFinancePolicy.receivableAgingDual(items, cutoff);
        assertEquals(0, new BigDecimal("10.00").compareTo(bucket(result.invoiceAging().buckets(), "0-30 天")));
        assertEquals(0, new BigDecimal("20.00").compareTo(bucket(result.invoiceAging().buckets(), "31-60 天")));
        assertEquals(0, new BigDecimal("20.00").compareTo(bucket(result.invoiceAging().buckets(), "61-90 天")));
        assertEquals(0, new BigDecimal("10.00").compareTo(bucket(result.invoiceAging().buckets(), "90 天以上")));
    }

    @Test
    void d11RepeatedCallbackIsDeterministic() {
        var activity = new ReceivableActivity(20, "客户甲", LocalDate.of(2026, 1, 15),
                LocalDate.of(2026, 3, 15), new BigDecimal("100.00"), List.of(
                new Movement("PAY", MovementType.PARTIAL_PAYMENT, new BigDecimal("40.00"))));
        var first = ApprovedFinancePolicy.receivableAgingDualFromActivity(
                List.of(activity), LocalDate.of(2026, 4, 15));
        var second = ApprovedFinancePolicy.receivableAgingDualFromActivity(
                List.of(activity), LocalDate.of(2026, 4, 15));
        assertEquals(first.invoiceAging().totalRemaining(), second.invoiceAging().totalRemaining());
        assertEquals(bucket(first.invoiceAging().buckets(), "61-90 天"),
                bucket(second.invoiceAging().buckets(), "61-90 天"));
    }

    @Test
    void d11DualReportPreviewShowsBothBasesAndCutoff() {
        var items = List.of(new Receivable(1, "客户甲", LocalDate.of(2026, 1, 15),
                LocalDate.of(2026, 3, 15), new BigDecimal("100.00"), new BigDecimal("100.00")));
        var result = ApprovedFinancePolicy.receivableAgingDual(items, LocalDate.of(2026, 4, 15));
        String preview = ApprovedFinancePolicy.renderDualAgingPreview(result);
        assertTrue(preview.contains("应收账龄（开票口径） 截至 2026-04-15"));
        assertTrue(preview.contains("应收逾期（到期口径） 截至 2026-04-15"));
        assertTrue(preview.contains("61-90 天: 100.00 (1 笔)"));
        assertTrue(preview.contains("逾期 31-60 天: 100.00 (1 笔)"));
        assertTrue(preview.contains("不自动核销或坏账"));
    }

    @Test
    void d11DualReportCsvHasBomAndBothBases() {
        var items = List.of(new Receivable(1, "客户甲", LocalDate.of(2026, 1, 15),
                LocalDate.of(2026, 3, 15), new BigDecimal("100.00"), new BigDecimal("100.00")));
        var result = ApprovedFinancePolicy.receivableAgingDual(items, LocalDate.of(2026, 4, 15));
        String csv = ApprovedFinancePolicy.renderDualAgingCsv(result);
        assertTrue(csv.startsWith("\uFEFF口径,桶,金额,笔数\n"));
        assertTrue(csv.contains("\"开票账龄\",\"61-90 天\",100.00,1"));
        assertTrue(csv.contains("\"到期逾期\",\"逾期 31-60 天\",100.00,1"));
    }

    private static CostMovement sale(String documentId, String lineId, String sku, int quantity,
                                     String unitCost, LocalDate postingDate) {
        return new CostMovement(documentId, lineId, sku, quantity, new BigDecimal(unitCost),
                null, null, CostType.SALE, null, CostBasis.MOVING_AVERAGE, postingDate,
                "OUT-" + documentId, "V-" + documentId, null, null, false, false);
    }

    private static CostMovement returned(String documentId, String lineId, String sku, int quantity,
                                         String unitCost, String currentUnitCost, ReturnKind kind,
                                         LocalDate postingDate) {
        return new CostMovement(documentId, lineId, sku, quantity, new BigDecimal(unitCost),
                new BigDecimal(unitCost), new BigDecimal(currentUnitCost), CostType.RETURN, kind,
                CostBasis.MOVING_AVERAGE, postingDate, "OUT-" + documentId, "V-" + documentId,
                "SALE-1", "OUT-SALE-1", false, false);
    }

    private static CostMovement closedReturn(String documentId, String lineId, String sku, int quantity,
                                             String unitCost, LocalDate postingDate) {
        return new CostMovement(documentId, lineId, sku, quantity, new BigDecimal(unitCost),
                new BigDecimal(unitCost), null, CostType.RETURN, ReturnKind.NORMAL_RESALABLE,
                CostBasis.MOVING_AVERAGE, postingDate, "OUT-" + documentId, "V-" + documentId,
                "SALE-C", "OUT-SALE-C", true, false);
    }

    private static BigDecimal bucket(List<AgingBucket> buckets, String label) {
        return buckets.stream().filter(item -> item.label().equals(label)).findFirst().orElseThrow().amount();
    }
}
