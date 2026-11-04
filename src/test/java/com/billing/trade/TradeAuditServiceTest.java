package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.db.Database;
import com.billing.infra.BusinessException;
import com.billing.platform.event.BusinessEventId;
import com.billing.support.TempDb;
import com.billing.trade.audit.TradeAuditEvent;
import com.billing.trade.audit.TradeAuditService;
import com.billing.trade.repository.TradeAuditRepository;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TradeAuditServiceTest {

    @TempDir
    Path temp;

    private Database database;
    private TradeAuditRepository repository;
    private TradeAuditService service;
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-04T08:00:00Z"), ZoneOffset.UTC);

    @BeforeEach
    void setUp() {
        database = TempDb.freshDatabase(temp);
        repository = new TradeAuditRepository(database.connections());
        service = new TradeAuditService(repository, database.transactions(), clock);
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    @Test
    @DisplayName("成功审计：业务事件与审计记录同事务写入，摘要保留业务字段")
    void successWritesEventAndAudit() {
        BusinessEventId eventId = service.recordSuccess("identity:1", "warehouse.create",
                "trade.masterdata", "WAREHOUSE", "1", "req-1", "trace-1",
                Map.of("code", "WH01", "name", "主仓", "shippingAddress", "测试地址"));

        assertTrue(repository.findEvent(eventId).isPresent());
        assertEquals(1, repository.countEvents());
        assertEquals(1, repository.countAudit());
        TradeAuditEvent audit = repository.findAuditsForEvent(eventId).get(0);
        assertEquals("SUCCESS", audit.result());
        assertEquals("identity:1", audit.actor());
        assertEquals("trade.masterdata", audit.domain());
        assertTrue(audit.changeSummary().contains("WH01"));
        assertTrue(repository.findEvent(eventId).orElseThrow().eventId().equals(eventId));
    }

    @Test
    @DisplayName("失败/拒绝审计：结果与原因写入，事件状态为 FAILED")
    void failureWritesReasonWithoutSecrets() {
        BusinessEventId eventId = service.recordFailure("identity:1", "purchase.post",
                "trade.purchase", "DOCUMENT", "99", "req-2", "trace-2", "DENIED",
                "缺少审核权限", Map.of("docType", "PURCHASE"));

        TradeAuditEvent audit = repository.findAuditsForEvent(eventId).get(0);
        assertEquals("DENIED", audit.result());
        assertEquals("缺少审核权限", audit.reason());
        assertEquals("FAILED", repository.findEvent(eventId).orElseThrow().status());
    }

    @Test
    @DisplayName("敏感字段拒绝进入审计；拒绝时不留下任何事件/审计")
    void sensitiveKeysAreRejectedBeforeWrite() {
        assertThrows(BusinessException.class, () -> service.recordSuccess("identity:1",
                "auth.login", "trade.security", "USER", "1", null, null,
                Map.of("userPin", "246810")));
        assertThrows(BusinessException.class, () -> service.recordSuccess("identity:1",
                "auth.login", "trade.security", "USER", "1", null, null,
                Map.of("nested", Map.of("password", "secret"))));

        assertEquals(0, repository.countEvents());
        assertEquals(0, repository.countAudit());
    }

    @Test
    @DisplayName("审计只接受明确的成功/失败结果，非法结果在服务层拒绝")
    void invalidResultIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> service.recordFailure("identity:1",
                "x", "trade", "X", "1", null, null, "SUCCESS", "bad", Map.of()));
        assertFalse(repository.findEvent(BusinessEventId.newId()).isPresent());
    }
}
