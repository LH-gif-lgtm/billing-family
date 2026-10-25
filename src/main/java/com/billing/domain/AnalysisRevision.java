package com.billing.domain;

/** Opaque local change marker; never displayed or used as an authorized business-data count. */
public record AnalysisRevision(long connectionChanges, long externalVersion) { }
