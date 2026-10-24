package com.billing.intelligence.model;

import com.billing.domain.Money;
import com.billing.domain.TxnType;
import java.util.Objects;

/** Unsaved local form input; merchant is temporary text, not a persisted transaction field. */
public record CategoryRequest(TxnType transactionType, Money amount, String merchant, String remark) {
    public CategoryRequest {
        Objects.requireNonNull(transactionType);
        Objects.requireNonNull(amount);
        merchant = merchant == null ? "" : merchant.strip();
        remark = remark == null ? "" : remark.strip();
    }
}
