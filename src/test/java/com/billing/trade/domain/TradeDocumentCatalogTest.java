package com.billing.trade.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.domain.DomainException;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TradeDocumentCatalogTest {

    @Test
    @DisplayName("单据类型：17 个参考类型，其中 16 个真实业务单据")
    void documentTypesMatchLegacyCatalog() {
        assertEquals(17, TradeDocumentType.values().length);
        assertEquals(16, TradeDocumentType.businessTypes().size());
        assertEquals(17, Set.of(TradeDocumentType.values()).size());

        assertEquals(-1, TradeDocumentType.OPENING_BALANCE.legacyId());
        assertFalse(TradeDocumentType.OPENING_BALANCE.businessDocument());
        assertEquals("p_purchase", TradeDocumentType.PURCHASE.legacyTable());
        assertEquals(TradeDocumentType.StockEffect.INBOUND,
                TradeDocumentType.PURCHASE.stockEffect());
        assertEquals(TradeDocumentType.StockEffect.TRANSFER,
                TradeDocumentType.TRANSFER.stockEffect());
    }

    @Test
    @DisplayName("单据子类：32 条参考记录 = 31 业务子类 + 1 期初余额伪类型")
    void subtypesMatchLegacyCatalog() {
        assertEquals(32, TradeDocumentSubtype.values().length);
        assertEquals(31, TradeDocumentSubtype.businessSubtypes().size());
        assertEquals(-1, TradeDocumentSubtype.OPENING_BALANCE.legacyKind());
        assertTrue(TradeDocumentSubtype.OPENING_BALANCE.isOpeningBalance());

        Set<String> keys = new HashSet<>();
        for (TradeDocumentSubtype subtype : TradeDocumentSubtype.values()) {
            assertTrue(keys.add(subtype.legacyTypeId() + "/" + subtype.legacyKind()),
                    "重复的 legacy 子类: " + subtype);
            assertEquals(subtype, TradeDocumentSubtype.find(
                    subtype.legacyTypeId(), subtype.legacyKind()).orElseThrow());
        }
    }

    @Test
    @DisplayName("每个子类都归属正确类型，且子类列表不串类型")
    void subtypeTypeAssociationsAreConsistent() {
        assertEquals(2, TradeDocumentSubtype.forType(TradeDocumentType.PURCHASE).size());
        assertEquals(8, TradeDocumentSubtype.forType(TradeDocumentType.LOAN).size());
        assertEquals(4, TradeDocumentSubtype.forType(TradeDocumentType.SETTLEMENT).size());
        assertTrue(TradeDocumentSubtype.forType(TradeDocumentType.OPENING_BALANCE)
                .stream().allMatch(TradeDocumentSubtype::isOpeningBalance));
        assertEquals(1, TradeDocumentSubtype.forType(TradeDocumentType.BANK_CASH).size());
    }

    @Test
    @DisplayName("旧状态 0/1 可映射，未知状态拒绝")
    void statusMappingIsExplicit() {
        assertEquals(TradeDocumentStatus.DRAFT,
                TradeDocumentStatus.fromLegacyCode(0));
        assertEquals(TradeDocumentStatus.POSTED,
                TradeDocumentStatus.fromLegacyCode(1));
        assertThrows(DomainException.class, () -> TradeDocumentStatus.fromLegacyCode(2));
    }

    @Test
    @DisplayName("权限操作 12 项、模块 15 组，编号唯一")
    void permissionsMatchLegacyShape() {
        assertEquals(12, TradeOperation.values().length);
        assertEquals(15, TradeModule.values().length);
        Set<Integer> ids = new HashSet<>();
        for (TradeModule module : TradeModule.values()) {
            assertTrue(ids.add(module.legacyPrivilId()), "重复模块编号: " + module);
        }
        assertEquals(TradeModule.PRICING,
                TradeModule.findByLegacyPrivilId(103).orElseThrow());
        assertEquals("反作废", TradeOperation.UNVOID.displayName());
    }
}
