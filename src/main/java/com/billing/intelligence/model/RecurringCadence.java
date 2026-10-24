package com.billing.intelligence.model;

import com.billing.domain.RecurrenceFrequency;

public enum RecurringCadence {
    WEEKLY(RecurrenceFrequency.WEEKLY, 1, "每周"),
    MONTHLY(RecurrenceFrequency.MONTHLY, 1, "每月"),
    QUARTERLY(RecurrenceFrequency.MONTHLY, 3, "每季度"),
    YEARLY(RecurrenceFrequency.YEARLY, 1, "每年");

    private final RecurrenceFrequency frequency;
    private final int intervalCount;
    private final String label;

    RecurringCadence(RecurrenceFrequency frequency, int intervalCount, String label) {
        this.frequency = frequency;
        this.intervalCount = intervalCount;
        this.label = label;
    }

    public RecurrenceFrequency frequency() { return frequency; }
    public int intervalCount() { return intervalCount; }
    public String label() { return label; }
}
