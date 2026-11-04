package com.billing.platform.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class BusinessEventIdTest {

    @Test
    @DisplayName("新事件 ID 是标准小写 UUID，可往返解析")
    void newIdRoundTrips() {
        BusinessEventId id = BusinessEventId.newId();
        assertEquals(id, BusinessEventId.parse(id.value()));
        assertEquals(id.value(), id.toString());
        assertEquals(36, id.value().length());
        assertNotEquals(id, BusinessEventId.newId());
    }

    @Test
    @DisplayName("解析时统一小写，拒绝非 UUID")
    void parseNormalizesAndValidates() {
        String upper = "550E8400-E29B-41D4-A716-446655440000";
        assertEquals(upper.toLowerCase(),
                BusinessEventId.parse(upper).value());
        assertThrows(IllegalArgumentException.class, () -> BusinessEventId.parse("not-a-uuid"));
        assertThrows(IllegalArgumentException.class, () -> BusinessEventId.parse(""));
    }
}
