package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.db.Database;
import com.billing.infra.BusinessException;
import com.billing.support.TempDb;
import com.billing.trade.audit.TradeAuditService;
import com.billing.trade.repository.TradeAuditRepository;
import com.billing.trade.repository.TradeMasterDataRepository;
import com.billing.trade.service.TradeMasterDataService;
import java.nio.file.Path;
import java.time.Clock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TradeMasterDataServiceTest {

    @TempDir
    Path temp;

    private Database database;
    private TradeMasterDataRepository repository;
    private TradeAuditRepository auditRepository;
    private TradeMasterDataService service;

    @BeforeEach
    void setUp() {
        database = TempDb.freshDatabase(temp);
        repository = new TradeMasterDataRepository(database.connections());
        auditRepository = new TradeAuditRepository(database.connections());
        TradeAuditService audit = new TradeAuditService(auditRepository,
                database.transactions(), Clock.systemDefaultZone());
        service = new TradeMasterDataService(repository, database.transactions(), audit);
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    @Test
    @DisplayName("创建仓库：主数据、业务事件、审计同事务提交")
    void createWarehouseWritesMasterDataAndAudit() {
        long id = service.createWarehouse("identity:1", "WH01", "主仓", "地址", true);
        assertTrue(id > 0);
        assertEquals("主仓", repository.findWarehouseByCode("WH01").orElseThrow().name());
        assertEquals(1, auditRepository.countEvents());
        assertEquals(1, auditRepository.countAudit());
        com.billing.trade.audit.TradeAuditEvent audit = auditRepository.findAudit(1).orElseThrow();
        assertEquals("warehouse.create", audit.action());
        assertEquals("identity:1", audit.actor());
        assertTrue(auditRepository.findEvent(audit.businessEventId()).isPresent());
    }

    @Test
    @DisplayName("重复编码失败：主数据与审计一起回滚，不留下半个事件")
    void failedCreateRollsBackMasterDataAndAudit() {
        service.createWarehouse("identity:1", "WH01", "主仓", null, false);
        assertEquals(1, auditRepository.countAudit());

        assertThrows(BusinessException.class, () -> service.createWarehouse("identity:1",
                "WH01", "重复仓", null, false));
        assertEquals(1, auditRepository.countEvents(), "失败创建不能留下业务事件");
        assertEquals(1, auditRepository.countAudit(), "失败创建不能留下审计");
    }
}
