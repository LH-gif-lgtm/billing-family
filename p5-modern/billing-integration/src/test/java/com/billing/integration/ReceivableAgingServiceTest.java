package com.billing.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.integration.finance.ApprovedFinancePolicy.Movement;
import com.billing.integration.finance.ApprovedFinancePolicy.MovementType;
import com.billing.integration.finance.ApprovedFinancePolicy.ReceivableActivity;
import com.billing.integration.finance.ReceivableAgingService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** D-11=B 业务服务：端口注入、双口径、CSV/预览、错误路径。 */
class ReceivableAgingServiceTest {
    private static final LocalDate CUTOFF = LocalDate.of(2026, 4, 15);

    @Test
    void generatesDualAgingFromPortWithPartialPaymentCreditAndRefund() {
        var activity = new ReceivableActivity(1, "客户甲", LocalDate.of(2026, 1, 15),
                LocalDate.of(2026, 3, 15), new BigDecimal("100.00"), List.of(
                new Movement("PAY", MovementType.PARTIAL_PAYMENT, new BigDecimal("20.00")),
                new Movement("CREDIT", MovementType.CREDIT_NOTE, new BigDecimal("10.00")),
                new Movement("REFUND", MovementType.REFUND, new BigDecimal("5.00"))));
        var service = new ReceivableAgingService(cutoff -> {
            assertEquals(CUTOFF, cutoff);
            return List.of(activity);
        });
        var result = service.generate(CUTOFF);
        assertEquals(0, new BigDecimal("75.00").compareTo(result.invoiceAging().totalRemaining()));
        assertEquals(0, new BigDecimal("75.00").compareTo(
                result.invoiceAging().buckets().stream()
                        .filter(b -> b.label().equals("61-90 天")).findFirst().orElseThrow().amount()));
        assertEquals(0, new BigDecimal("75.00").compareTo(
                result.overdueAging().buckets().stream()
                        .filter(b -> b.label().equals("逾期 31-60 天")).findFirst().orElseThrow().amount()));
        assertTrue(service.preview(CUTOFF).contains("应收账龄（开票口径） 截至 2026-04-15"));
        assertTrue(service.exportCsv(CUTOFF).contains("\"开票账龄\",\"61-90 天\",75.00,1"));
    }

    @Test
    void rejectsNullCutoffAndNullPortResult() {
        var service = new ReceivableAgingService(cutoff -> null);
        assertThrows(IllegalArgumentException.class, () -> service.generate(null));
        assertThrows(IllegalStateException.class, () -> service.generate(CUTOFF));
    }

    @Test
    void propagatesInvalidInvoiceDateFromPort() {
        var activity = new ReceivableActivity(2, "客户乙", LocalDate.of(2026, 5, 1),
                null, new BigDecimal("10.00"), List.of());
        var service = new ReceivableAgingService(cutoff -> List.of(activity));
        assertThrows(IllegalArgumentException.class, () -> service.generate(CUTOFF));
    }
}
