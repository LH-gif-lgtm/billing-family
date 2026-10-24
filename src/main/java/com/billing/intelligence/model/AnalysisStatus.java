package com.billing.intelligence.model;

/** Stable states shared by every local analysis module. */
public enum AnalysisStatus {
    READY,
    INSUFFICIENT_DATA,
    NO_PERMISSION,
    FAILED,
    IGNORED,
    STALE
}
