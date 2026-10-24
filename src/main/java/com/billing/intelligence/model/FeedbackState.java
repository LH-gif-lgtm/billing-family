package com.billing.intelligence.model;

/**
 * User feedback state reserved by the unified result contract.
 *
 * <p>Phase 4B produces {@link #UNREVIEWED} only. Persisting the other states requires the
 * separately approved Schema V3 design and is intentionally not implemented here.</p>
 */
public enum FeedbackState {
    UNREVIEWED,
    CONFIRMED,
    IGNORED,
    NOT_DUPLICATE
}
