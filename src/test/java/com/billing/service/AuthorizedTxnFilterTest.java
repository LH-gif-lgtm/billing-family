package com.billing.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.domain.DataVisibility;
import com.billing.domain.Money;
import com.billing.domain.TxnQuery;
import com.billing.domain.TxnStatus;
import com.billing.domain.TxnType;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AuthorizedTxnFilterTest extends ServiceTestBase {

    @Test
    @DisplayName("授权筛选：单状态/单类型不能用 NULL 补槽导致过滤失效")
    void singleValueFiltersDoNotSilentlyDisableThemselves() {
        LocalDateTime noon = LocalDate.of(2026, 9, 15).atTime(12, 0);
        familyFinanceService.createTransaction(adminActor(), TransactionCommand
                .income(Money.parse("1000"), cashAccountId, salaryCategoryId, noon)
                .confirmedByUser(), DataVisibility.PRIVATE);
        familyFinanceService.createTransaction(adminActor(), TransactionCommand
                .expense(Money.parse("200"), cashAccountId, foodCategoryId, noon.plusHours(1))
                .confirmedByUser(), DataVisibility.PRIVATE);
        SaveOutcome voided = familyFinanceService.createTransaction(adminActor(), TransactionCommand
                .expense(Money.parse("77"), cashAccountId, foodCategoryId, noon.plusHours(2))
                .confirmedByUser(), DataVisibility.PRIVATE);
        familyFinanceService.voidTransaction(adminActor(), voided.txnId(), "筛选回归");

        var normal = familyFinanceService.transactions(adminActor(),
                TxnQuery.builder().pageSize(100).build());
        assertEquals(2, normal.totalCount(), "默认只看正常账单");
        assertTrue(normal.items().stream()
                .allMatch(view -> view.txn().status() == TxnStatus.NORMAL));

        var expenses = familyFinanceService.transactions(adminActor(),
                TxnQuery.builder().types(java.util.Set.of(TxnType.EXPENSE)).pageSize(100).build());
        assertEquals(1, expenses.totalCount(), "只筛支出不能把收入带进来");
        assertTrue(expenses.items().stream()
                .allMatch(view -> view.txn().txnType() == TxnType.EXPENSE));

        var voidedOnly = familyFinanceService.transactions(adminActor(),
                TxnQuery.builder().statuses(java.util.Set.of(TxnStatus.VOID)).pageSize(100).build());
        assertEquals(1, voidedOnly.totalCount(), "只看已作废不能把正常账单带进来");
        assertTrue(voidedOnly.items().stream()
                .allMatch(view -> view.txn().status() == TxnStatus.VOID));
    }
}
