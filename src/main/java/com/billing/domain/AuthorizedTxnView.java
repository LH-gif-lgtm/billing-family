package com.billing.domain;

import java.util.Objects;

/** Authorized transaction projection with its security owner for scoped analysis. */
public record AuthorizedTxnView(TxnView view, long ownerMemberId) {
    public AuthorizedTxnView {
        Objects.requireNonNull(view);
    }
}
