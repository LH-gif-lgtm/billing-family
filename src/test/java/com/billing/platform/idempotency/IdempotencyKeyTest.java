package com.billing.platform.idempotency;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class IdempotencyKeyTest {

    @Test
    @DisplayName("幂等键接受可见 ASCII，去掉首尾空白")
    void acceptsSafeKeys() {
        assertEquals("purchase:42", IdempotencyKey.of("  purchase:42  ").value());
        assertEquals("retry_2026-11-04", IdempotencyKey.of("retry_2026-11-04").value());
    }

    @Test
    @DisplayName("幂等键拒绝空白、控制字符、中文与超长值")
    void rejectsUnsafeKeys() {
        assertThrows(IllegalArgumentException.class, () -> IdempotencyKey.of(""));
        assertThrows(IllegalArgumentException.class, () -> IdempotencyKey.of("a b"));
        assertThrows(IllegalArgumentException.class, () -> IdempotencyKey.of("采购-1"));
        assertThrows(IllegalArgumentException.class,
                () -> IdempotencyKey.of("a".repeat(201)));
    }

    @Test
    @DisplayName("幂等记录要求 64 位小写 SHA-256 指纹")
    void recordValidatesFingerprint() {
        String fingerprint = "a".repeat(64);
        IdempotencyRecord record = new IdempotencyRecord(IdempotencyKey.of("k1"),
                "purchase.post", fingerprint, "doc-1", Instant.parse("2026-11-04T09:00:00Z"));
        assertEquals("doc-1", record.resultReference());
        assertThrows(IllegalArgumentException.class,
                () -> new IdempotencyRecord(IdempotencyKey.of("k2"), "purchase.post",
                        "ABC", null, Instant.now()));
    }
}
