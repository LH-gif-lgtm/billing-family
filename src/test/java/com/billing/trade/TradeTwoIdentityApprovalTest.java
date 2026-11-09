package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppConfig;
import com.billing.app.AppContext;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.app.TradeServices;
import com.billing.db.Database;
import com.billing.domain.FamilyRole;
import com.billing.infra.BusinessException;
import com.billing.security.AccessContext;
import com.billing.support.TempDb;
import com.billing.trade.domain.BusinessPeriod;
import com.billing.trade.domain.Goods;
import com.billing.trade.domain.Party;
import com.billing.trade.domain.Quantity;
import com.billing.trade.domain.Sku;
import com.billing.trade.domain.Unit;
import com.billing.trade.domain.UnitPrice;
import com.billing.trade.domain.Warehouse;
import com.billing.trade.repository.TradeOrderRepository;
import com.billing.trade.security.TradeAccessDeniedException;
import com.billing.trade.security.TradeIdentityService;
import com.billing.trade.service.TradeDocumentCommands;
import com.billing.trade.service.TradeOrderService;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 双 Billing 登录身份：A 建单提交，A 自审失败，B 登录后审核成功。
 *
 * <p>这里使用真实 {@link com.billing.security.AuthenticationService} 与
 * {@link com.billing.security.SecuritySession} 切换会话；不是手工伪造 operatorId。
 */
class TradeTwoIdentityApprovalTest {

    @TempDir
    Path temp;

    private Database database;
    private AppServices services;
    private TradeServices trade;
    private TradeIdentityService identity;
    private AccessContext contextA;
    private AccessContext contextB;
    private long operatorA;
    private long operatorB;
    private long partyId;
    private long warehouseId;
    private long skuId;
    private long unitId;

    @BeforeEach
    void setUp() {
        database = TempDb.freshDatabase(temp);
        services = AppServices.create(database, TempDb.paths(temp), AppVersion.VERSION);
        var authentication = services.authenticationService();
        var identities = authentication.identities();
        long identityA = identities.get(0).id();
        authentication.initializeCredential(identityA, "PIN", "135790".toCharArray());
        contextA = authentication.authenticate(identityA, "135790".toCharArray());
        services.securitySession().switchTo(contextA);

        long identityB = services.familyCollaborationService().createMember(contextA,
                "审核人B", FamilyRole.ADMIN);
        authentication.initializeCredential(identityB, "PIN", "246813".toCharArray());
        contextB = authentication.authenticate(identityB, "246813".toCharArray());

        trade = TradeServices.create(database);
        identity = new TradeIdentityService(trade.operators(), trade.authorization(),
                database.transactions(), trade.audit(),
                services.securitySession()::requireCurrent);
        services.securitySession().switchTo(contextA);
        identity.bindCurrent("TRADE-A", "制单人A", true);
        operatorA = identity.currentOperator().id();
        services.securitySession().switchTo(contextB);
        identity.bindCurrent("TRADE-B", "审核人B", true);
        operatorB = identity.currentOperator().id();

        trade.periods().upsert(new BusinessPeriod(0, "2026-11", LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30), "OPEN"));
        unitId = trade.masterData().insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE"));
        warehouseId = trade.masterData().insertWarehouse(new Warehouse(0, "WH01", "主仓",
                null, null, null, false, "ACTIVE"));
        partyId = trade.masterData().insertParty(new Party(0, "S001", "供应商", null,
                null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(partyId, "SUPPLIER");
        long goodsId = trade.masterData().insertGoods(new Goods(0, "G001", "商品", "GOODS",
                unitId, 0, "ACTIVE", null));
        skuId = trade.masterData().insertSku(new Sku(0, goodsId, "G001", null, unitId, "ACTIVE"));
        trade.masterData().insertSkuUnit(skuId, unitId, 1, 1, true);
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    @Test
    @DisplayName("A 创建并提交，A 自审被拒，B 用独立登录身份审核成功")
    void twoRealIdentitiesApproveWithSeparation() {
        services.securitySession().switchTo(contextA);
        long orderId = trade.orderService().create(operatorA, new TradeOrderService.Create(
                true, partyId, warehouseId, LocalDate.of(2026, 11, 7),
                List.of(new TradeDocumentCommands.Line(skuId, unitId, 1, 1,
                        Quantity.of("10"), UnitPrice.of("5.00"), 0, "双身份订单", null))),
                "TWO-ID-ORDER");
        trade.orderService().submit(orderId, operatorA);
        assertEquals("DRAFT", trade.orders().find(orderId).orElseThrow().status());

        assertThrows(BusinessException.class, () -> trade.orderService().approve(
                orderId, operatorA, "A 自审"));
        assertThrows(TradeAccessDeniedException.class, () ->
                identity.requireOperator(operatorB));
        assertEquals("DRAFT", trade.orders().find(orderId).orElseThrow().status(),
                "自审失败不能改变订单状态");

        services.securitySession().switchTo(contextB);
        assertEquals(operatorB, identity.currentOperator().id());
        TradeOrderRepository.Order pending = trade.orders().find(orderId).orElseThrow();
        assertEquals(operatorA, pending.submittedBy());
        assertTrue(trade.orders().pendingApproval("PURCHASE").stream()
                .anyMatch(order -> order.id() == orderId));

        trade.orderService().approve(orderId, operatorB, "B 已复核");
        TradeOrderRepository.Order approved = trade.orders().find(orderId).orElseThrow();
        assertEquals("APPROVED", approved.status());
        assertEquals(operatorA, approved.submittedBy());
        assertEquals(operatorB, approved.approvedBy());
        assertEquals("B 已复核", approved.approvalNote());

        services.securitySession().switchTo(contextA);
        assertEquals("APPROVED", trade.orders().find(orderId).orElseThrow().status());
        assertEquals(operatorB, trade.orders().find(orderId).orElseThrow().approvedBy());
        assertTrue(trade.audit().history("PURCHASE_ORDER", Long.toString(orderId)).stream()
                .anyMatch(event -> "order.approve".equals(event.action())
                        && event.actor().contains(Long.toString(operatorB))));
        assertTrue(contextA.identityId() != contextB.identityId());
        assertTrue(operatorA != operatorB);
    }

    @Test
    @DisplayName("未绑定或停用的商贸身份不能取得当前操作员")
    void unboundIdentityIsRejected() {
        var authentication = services.authenticationService();
        long third = services.familyCollaborationService().createMember(contextA,
                "未绑定成员", FamilyRole.ADMIN);
        authentication.initializeCredential(third, "PIN", "112233".toCharArray());
        AccessContext unbound = authentication.authenticate(third, "112233".toCharArray());
        services.securitySession().switchTo(unbound);
        assertThrows(TradeAccessDeniedException.class, identity::currentOperator);
    }
}
