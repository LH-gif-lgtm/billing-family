package com.billing.trade.service;

import com.billing.db.TxManager;
import com.billing.domain.FamilyRole;
import com.billing.security.AccessContext;
import com.billing.security.AuthenticationService;
import com.billing.security.SecuritySession;
import com.billing.trade.audit.TradeAuditService;
import com.billing.trade.repository.TradeInventoryPermissionRepository;
import com.billing.trade.repository.TradeMasterDataRepository;
import com.billing.trade.security.InventoryAction;
import com.billing.trade.security.TradeAccessDeniedException;
import com.billing.trade.security.TradeAuthorizationService;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/** Session-bound inventory permissions, using the existing trade and family security systems. */
public final class TradeInventoryAccessService {
    private final TradeInventoryPermissionRepository permissions;
    private final TradeMasterDataRepository master;
    private final TradeAuthorizationService authorization;
    private final SecuritySession sessions;
    private final AuthenticationService authentication;
    private final TxManager transactions;
    private final TradeAuditService audit;

    public TradeInventoryAccessService(TradeInventoryPermissionRepository permissions,
            TradeMasterDataRepository master, TradeAuthorizationService authorization,
            SecuritySession sessions, AuthenticationService authentication,
            TxManager transactions, TradeAuditService audit) {
        this.permissions = Objects.requireNonNull(permissions);
        this.master = Objects.requireNonNull(master);
        this.authorization = Objects.requireNonNull(authorization);
        this.sessions = Objects.requireNonNull(sessions);
        this.authentication = Objects.requireNonNull(authentication);
        this.transactions = Objects.requireNonNull(transactions);
        this.audit = Objects.requireNonNull(audit);
    }

    public AccessContext require(long operatorId, InventoryAction action, long... warehouseIds) {
        return deniedAudit(operatorId, action.name(), () -> {
            AccessContext context = requireAction(operatorId, action);
            for (long warehouseId : warehouseIds) {
                if (!permissions.hasWarehouse(operatorId, warehouseId, action)) {
                    throw new TradeAccessDeniedException("未获得该仓库对应库存操作的授权。");
                }
            }
            return context;
        });
    }

    /** Empty scope means no visible warehouses, never all warehouses. No permission cache. */
    /** UI capability probe; still requires a live session bound to the operator. */
    public boolean hasAction(long operatorId, InventoryAction action) {
        requireAction(operatorId, action);
        return true;
    }

    /** Non-throwing capability probe for rendering optional columns. */
    public boolean can(long operatorId, InventoryAction action) {
        try {
            requireAction(operatorId, action);
            return true;
        } catch (com.billing.infra.BusinessException denied) {
            return false;
        }
    }

    /** UI capability probe for one warehouse; still requires a live session. */
    public boolean hasWarehouse(long operatorId, long warehouseId, InventoryAction action) {
        requireAction(operatorId, action);
        return permissions.hasWarehouse(operatorId, warehouseId, action);
    }

    /** Reject results collected across an identity or permission change. */
    <T> T readStable(long operatorId, Supplier<T> work) {
        long generation = sessions.generation();
        long permissionGeneration = sessions.permissionGeneration();
        AccessContext context = authorization.requireCurrentOperator(sessions, operatorId);
        T result = work.get();
        authorization.requireUnchangedSession(sessions, operatorId, context, generation);
        if (sessions.permissionGeneration() != permissionGeneration) {
            throw new TradeAccessDeniedException("库存读取期间授权已变化，请重新查询。");
        }
        return result;
    }

    void requireGlobalCostScope(long operatorId) {
        AccessContext current = require(operatorId, InventoryAction.COST);
        List<Long> scope = visibleWarehouseIds(operatorId, InventoryAction.COST);
        if (current.role() != FamilyRole.ADMIN || scope.isEmpty() || master.listWarehouses()
                .stream().filter(w -> !"SYS-TRANSIT".equals(w.code()))
                .anyMatch(w -> !scope.contains(w.id()))) {
            throw new TradeAccessDeniedException("全账套库存复算需要管理员和全部业务仓的成本授权。");
        }
    }

    /**
     * Seed the new fine-grained action/warehouse rows for the operator that is being bound
     * to the current administrator identity. The legacy module grant alone never implies a
     * warehouse action; this method exists only for the one-time binding path.
     */
    public void grantDefaults(long operatorId, boolean manager) {
        AccessContext current = sessions.requireCurrent();
        var operator = authorization.operator(operatorId);
        if (operator.identityId() == null || operator.identityId() != current.identityId()) {
            throw new TradeAccessDeniedException("只能为当前登录身份绑定后的操作员授予默认库存权限。");
        }
        if (current.role() != FamilyRole.ADMIN) {
            throw new TradeAccessDeniedException("只有家庭管理员可以授予默认库存权限。");
        }
        transactions.inTransaction(() -> {
            for (InventoryAction action : InventoryAction.values()) {
                boolean allowed = action != InventoryAction.COST
                        && action != InventoryAction.EXPORT
                        && (manager || (!action.writes()
                        && action != InventoryAction.COST && action != InventoryAction.EXPORT));
                permissions.setAction(operatorId, action, allowed);
            }
            audit.recordSuccess("operator:" + operatorId, "inventory.scope.defaults",
                    "trade.security", "TRADE_OPERATOR", Long.toString(operatorId), null, null,
                    Map.of("manager", manager, "warehouses", 0));
            return null;
        });
        sessions.notifyPermissionsChanged();
    }

    public List<Long> visibleWarehouseIds(long operatorId, InventoryAction action) {
        return deniedAudit(operatorId, action.name(), () -> {
            long generation = sessions.generation();
            AccessContext expected = requireAction(operatorId, action);
            return transactions.inTransaction(() -> {
                authorization.requireUnchangedSession(sessions, operatorId, expected, generation);
                requireAction(operatorId, action);
                List<Long> result = permissions.warehouses(operatorId, action);
                authorization.requireUnchangedSession(sessions, operatorId, expected, generation);
                return result;
            });
        });
    }

    public void setAction(long actor, long targetOperator, InventoryAction action, boolean allowed) {
        change(actor, targetOperator, action, null, allowed);
    }

    public void setWarehouse(long actor, long targetOperator, long warehouse,
                             InventoryAction action, boolean allowed) {
        change(actor, targetOperator, action, warehouse, allowed);
    }

    private void change(long actor, long target, InventoryAction action, Long warehouse, boolean allowed) {
        deniedAudit(actor, "scope.change", () -> {
            long generation = sessions.generation();
            AccessContext expected = requireManager(actor);
            transactions.inTransaction(() -> {
                authorization.requireUnchangedSession(sessions, actor, expected, generation);
                requireManager(actor);
                var recipient = authorization.operator(target);
                if (allowed && (recipient.identityId() == null || !"ACTIVE".equals(recipient.status()))) {
                    throw new TradeAccessDeniedException("只能向已绑定且启用的商贸操作员授予权限。");
                }
                if (warehouse == null) {
                    permissions.setAction(target, action, allowed);
                } else {
                    var record = master.findWarehouseById(warehouse).orElseThrow(
                            () -> new TradeAccessDeniedException("授权仓库不存在。"));
                    if ("SYS-TRANSIT".equals(record.code())) {
                        throw new TradeAccessDeniedException("系统在途仓不可直接授权，请通过原调拨单操作。");
                    }
                    if (allowed && !"ACTIVE".equals(record.status())) {
                        throw new TradeAccessDeniedException("不能向停用仓库新增授权。");
                    }
                    permissions.setWarehouse(target, warehouse, action, allowed);
                }
                authorization.requireUnchangedSession(sessions, actor, expected, generation);
                audit.recordSuccess("operator:" + actor, "inventory.scope.change", "trade.security",
                        "TRADE_OPERATOR", Long.toString(target), null, null,
                        Map.of("action", action.name(), "warehouse", warehouse == null ? "FUNCTION" : warehouse,
                                "allowed", allowed));
            });
            sessions.notifyPermissionsChanged();
            return null;
        });
    }

    private AccessContext requireManager(long actor) {
        AccessContext context = authorization.requireBound(sessions, actor,
                TradeModule.SYSTEM, TradeOperation.EDIT);
        authentication.requireAdmin(context);
        authentication.requireRecentVerification(context);
        return context;
    }

    private AccessContext requireAction(long operator, InventoryAction action) {
        AccessContext context = authorization.requireCurrentOperator(sessions, operator);
        if ((context.role() == FamilyRole.GUEST && action.writes())
                || !permissions.hasAction(operator, action)) {
            throw new TradeAccessDeniedException("当前身份未获得库存动作权限：" + action.name());
        }
        return context;
    }

    private <T> T deniedAudit(long operator, String action, Supplier<T> work) {
        try {
            return work.get();
        } catch (com.billing.infra.BusinessException denied) {
            // External calls record after the transaction has rolled back. No submitted identity is trusted.
            AccessContext current = sessions.currentOrNull();
            audit.recordFailure(current == null ? "unauthenticated" : "identity:" + current.identityId(),
                    "inventory.access.denied", "trade.security", "TRADE_OPERATOR", Long.toString(operator),
                    null, null, "DENIED", "当前身份或权限检查拒绝",
                    Map.of("action", action));
            throw denied;
        }
    }
}
