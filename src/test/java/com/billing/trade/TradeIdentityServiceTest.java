package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.TradeServices;
import com.billing.db.Database;
import com.billing.domain.FamilyRole;
import com.billing.security.AccessContext;
import com.billing.support.TempDb;
import com.billing.trade.security.TradeAccessDeniedException;
import com.billing.trade.security.TradeIdentityService;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import java.nio.file.Path;
import java.time.LocalDateTime;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TradeIdentityServiceTest {

    @TempDir
    Path temp;

    private Database database;
    private TradeServices trade;
    private TradeIdentityService identity;

    @BeforeEach
    void setUp() {
        database = TempDb.freshDatabase(temp);
        trade = TradeServices.create(database);
        AccessContext admin = context(FamilyRole.ADMIN, 101);
        identity = new TradeIdentityService(trade.operators(), trade.authorization(),
                database.transactions(), trade.audit(), () -> admin);
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    @Test
    @DisplayName("未绑定身份不能获得商贸操作员")
    void unboundIdentityIsRejected() {
        assertThrows(TradeAccessDeniedException.class, () -> identity.currentOperator());
    }

    @Test
    @DisplayName("管理员绑定后当前身份可解析为操作员，且重复绑定幂等")
    void bindCurrentIsIdempotent() {
        var first = identity.bindCurrent("UI_ADMIN", "工作台管理员", true);
        var second = identity.bindCurrent("UI_ADMIN_2", "另一个名字", true);
        assertEquals(first.id(), second.id());
        assertEquals(101L, identity.currentOperator().identityId());
        assertTrue(trade.operators().hasPermission(first.id(),
                TradeModule.PURCHASE, TradeOperation.AUDIT));
    }

    @Test
    @DisplayName("非管理员不能绑定商贸操作员")
    void nonAdminCannotBind() {
        AccessContext member = context(FamilyRole.MEMBER, 102);
        TradeIdentityService memberService = new TradeIdentityService(trade.operators(),
                trade.authorization(), database.transactions(), trade.audit(), () -> member);
        assertThrows(TradeAccessDeniedException.class,
                () -> memberService.bindCurrent("MEMBER", "成员", false));
    }

    @Test
    @DisplayName("不得冒用其他操作员 ID")
    void cannotSpoofOtherOperator() {
        var operator = identity.bindCurrent("UI_ADMIN", "管理员", true);
        assertThrows(TradeAccessDeniedException.class,
                () -> identity.requireOperator(operator.id() + 1));
        assertEquals(operator.id(), identity.requireOperator(operator.id()).id());
    }

    private static AccessContext context(FamilyRole role, long memberId) {
        LocalDateTime now = LocalDateTime.now();
        return new AccessContext("session-12345678901234567890123456789012",
                memberId, 1, memberId, role, now, now);
    }
}
