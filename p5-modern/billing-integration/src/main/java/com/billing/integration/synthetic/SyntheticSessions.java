package com.billing.integration.synthetic;

import static com.billing.integration.contract.Contracts.*;
import com.billing.integration.contract.Contracts.Module;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** 合成权限与会话：默认拒绝、代次撤销、10 类演示身份。 */
public final class SyntheticSessions {
    public static final String[] IDENTITY_NAMES = {
            "管理员", "采购操作员", "销售操作员", "A 仓操作员", "B 仓操作员", "双仓操作员",
            "无成本权限", "无导出权限", "只读成员", "无授权成员"
    };

    private SyntheticSessions() {}

    public static List<SessionContext> identities() {
        var all = EnumSet.allOf(Module.class);
        var list = new ArrayList<SessionContext>();
        list.add(new SessionContext(1, 11, IDENTITY_NAMES[0], all, Set.of(1L, 2L), true, true, false, 1));
        list.add(new SessionContext(2, 12, IDENTITY_NAMES[1],
                EnumSet.of(Module.PROCUREMENT, Module.INVENTORY, Module.DECISIONS, Module.REPORTS),
                Set.of(1L, 2L), true, true, false, 1));
        list.add(new SessionContext(3, 13, IDENTITY_NAMES[2],
                EnumSet.of(Module.SALES, Module.INVENTORY, Module.DECISIONS, Module.REPORTS),
                Set.of(1L, 2L), true, true, false, 1));
        list.add(new SessionContext(4, 14, IDENTITY_NAMES[3],
                EnumSet.of(Module.INVENTORY, Module.PROCUREMENT, Module.SALES, Module.DECISIONS, Module.REPORTS),
                Set.of(1L), false, true, false, 1));
        list.add(new SessionContext(5, 15, IDENTITY_NAMES[4],
                EnumSet.of(Module.INVENTORY, Module.PROCUREMENT, Module.SALES, Module.DECISIONS, Module.REPORTS),
                Set.of(2L), false, true, false, 1));
        list.add(new SessionContext(6, 16, IDENTITY_NAMES[5], all, Set.of(1L, 2L), true, true, false, 1));
        list.add(new SessionContext(7, 17, IDENTITY_NAMES[6], all, Set.of(1L, 2L), false, true, false, 1));
        list.add(new SessionContext(8, 18, IDENTITY_NAMES[7], all, Set.of(1L, 2L), true, false, false, 1));
        list.add(new SessionContext(9, 19, IDENTITY_NAMES[8], all, Set.of(1L, 2L), true, false, true, 1));
        list.add(new SessionContext(10, 20, IDENTITY_NAMES[9], EnumSet.noneOf(Module.class), Set.of(),
                false, false, false, 1));
        return list;
    }

    /** 可撤销的会话存储；每次切换/撤权递增代次。 */
    public static final class Store implements SessionStore {
        private SessionContext current;
        private long generation = 1;

        @Override public SessionContext current() { return current; }

        @Override public void switchTo(SessionContext context) {
            generation++;
            current = context == null ? null : new SessionContext(context.userId(), context.operatorId(),
                    context.displayName(), context.modules(), context.warehouses(), context.cost(),
                    context.export(), context.readOnly(), generation);
        }

        @Override public void revokeModule(Module module) {
            if (current == null) return;
            var modules = current.modules().isEmpty()
                    ? EnumSet.noneOf(Module.class) : EnumSet.copyOf(current.modules());
            modules.remove(module);
            current = new SessionContext(current.userId(), current.operatorId(), current.displayName(), modules,
                    current.warehouses(), current.cost(), current.export(), current.readOnly(), ++generation);
        }

        @Override public void revokeWarehouse(long warehouseId) {
            if (current == null) return;
            var warehouses = new java.util.HashSet<>(current.warehouses());
            warehouses.remove(warehouseId);
            current = new SessionContext(current.userId(), current.operatorId(), current.displayName(),
                    current.modules(), warehouses, current.cost(), current.export(), current.readOnly(), ++generation);
        }

        @Override public void revokeCost() {
            if (current == null) return;
            current = new SessionContext(current.userId(), current.operatorId(), current.displayName(),
                    current.modules(), current.warehouses(), false, current.export(), current.readOnly(), ++generation);
        }

        @Override public void revokeExport() {
            if (current == null) return;
            current = new SessionContext(current.userId(), current.operatorId(), current.displayName(),
                    current.modules(), current.warehouses(), current.cost(), false, current.readOnly(), ++generation);
        }

        @Override public long generation() { return generation; }
    }

    /** 统一访问检查：默认拒绝，不信任界面传入的身份或仓库范围。 */
    public static SessionContext require(SessionStore store, Module module, Long warehouseId,
                                         boolean needCost, boolean needExport) {
        var session = store.current();
        if (session == null) throw new AccessDeniedException(ErrorCode.NO_SESSION, "当前没有演示身份。");
        if (session.operatorId() <= 0) throw new AccessDeniedException(ErrorCode.MODULE_DENIED,
                "当前身份未绑定商贸操作员。");
        if (!session.has(module)) throw new AccessDeniedException(ErrorCode.MODULE_DENIED,
                "当前身份无「" + module + "」权限。");
        if (warehouseId != null && !session.canSee(warehouseId)) throw new AccessDeniedException(
                ErrorCode.WAREHOUSE_DENIED, "当前身份未获授权访问该仓。");
        if (needCost && !session.canCost()) throw new AccessDeniedException(ErrorCode.COST_DENIED,
                "当前身份无 COST 权限。");
        if (needExport && !session.canExport()) throw new AccessDeniedException(ErrorCode.EXPORT_DENIED,
                "当前身份无 EXPORT 权限。");
        return session;
    }
}
