package com.billing.domain;

import java.util.Objects;

/** Authorized transaction projection with its security owner for scoped analysis. */
public record AuthorizedTxnView(TxnView view, long ownerMemberId, DataVisibility visibility) {
    public AuthorizedTxnView {
        Objects.requireNonNull(view);
        Objects.requireNonNull(visibility);
    }

    public AuthorizedTxnView(TxnView view, long ownerMemberId) {
        this(view, ownerMemberId, DataVisibility.PRIVATE);
    }
}
