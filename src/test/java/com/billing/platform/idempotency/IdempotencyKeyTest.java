package com.billing.platform.idempotency;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class IdempotencyKeyTest {

    @Test
    @DisplayName("幂等键接受可见 ASCII，支持显式作用域")
    void acceptsSafeKeys() {
        assertEquals("purchase:42", IdempotencyKey.of("  purchase:42  ").value());
        assertEquals("default", IdempotencyKey.of("retry_2026-11-04").scope());
        assertEquals("trade.purchase", IdempotencyKey.of("trade.purchase", "k1").scope());
    }

    @Test
    @DisplayName("幂等键拒绝空白、控制字符、中文与超长值")
    void rejectsUnsafeKeys() {
        assertThrows(IllegalArgumentException.class, () -> IdempotencyKey.of(""));
        assertThrows(IllegalArgumentException.class, () -> IdempotencyKey.of("a b"));
        assertThrows(IllegalArgumentException.class, () -> IdempotencyKey.of("采购-1"));
        assertThrows(IllegalArgumentException.class, () -> IdempotencyKey.of("a".repeat(201)));
        assertThrows(IllegalArgumentException.class,
                () -> IdempotencyKey.of("bad scope", "k1"));
    }

    @Test
    @DisplayName("幂等记录要求 64 位小写 SHA-256 指纹，完成态必须有结果引用")
    void recordValidatesFingerprintAndResult() {
        String fingerprint = "a".repeat(64);
        LocalDateTime now = LocalDateTime.of(2026, 11, 4, 9, 0);
        IdempotencyRecord record = new IdempotencyRecord(IdempotencyKey.of("k1"),
                "purchase.post", fingerprint, IdempotencyStatus.COMPLETED, "doc-1", now, now);
        assertEquals("doc-1", record.resultReference());
        assertThrows(IllegalArgumentException.class,
                () -> new IdempotencyRecord(IdempotencyKey.of("k2"), "purchase.post",
                        "ABC", IdempotencyStatus.PENDING, null, now, now));
        assertThrows(IllegalArgumentException.class,
                () -> new IdempotencyRecord(IdempotencyKey.of("k3"), "purchase.post",
                        fingerprint, IdempotencyStatus.COMPLETED, null, now, now));
    }

    @Test
    @DisplayName("请求指纹由规范化请求文本计算，稳定且不可伪造格式")
    void requestFingerprintIsStable() {
        IdempotencyKey key = IdempotencyKey.of("trade", "k1");
        IdempotencyRequest first = IdempotencyRequest.of(key, "purchase.post", "amount=100;qty=2");
        IdempotencyRequest same = IdempotencyRequest.of(key, "purchase.post", "amount=100;qty=2");
        IdempotencyRequest different = IdempotencyRequest.of(key, "purchase.post", "amount=101;qty=2");
        assertEquals(first.requestFingerprint(), same.requestFingerprint());
        assertEquals(64, first.requestFingerprint().length());
        assertThrows(IllegalArgumentException.class,
                () -> new IdempotencyRequest(key, "purchase.post", "not-a-fingerprint"));
        org.junit.jupiter.api.Assertions.assertNotEquals(
                first.requestFingerprint(), different.requestFingerprint());
    }
}
