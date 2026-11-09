package com.billing.trade.service;

import com.billing.db.TxManager;
import com.billing.security.SecuritySession;
import com.billing.trade.security.TradeAccessDeniedException;
import com.billing.trade.security.TradeAuthorizationService;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import java.util.function.Supplier;

/** Shared read lifecycle for existing module grants; no implicit operator or permission. */
public final class TradeReadAccess {
    private final TradeAuthorizationService authorization;
    private final SecuritySession sessions;
    private final TxManager transactions;

    public TradeReadAccess(TradeAuthorizationService authorization, SecuritySession sessions,
                           TxManager transactions) {
        this.authorization = authorization;
        this.sessions = sessions;
        this.transactions = transactions;
    }

    long operatorId() {
        return authorization.currentOperator(sessions).id();
    }

    <T> T read(long operator, TradeModule module, Supplier<T> query) {
        long generation = sessions == null ? -1 : sessions.generation();
        long permissions = sessions == null ? -1 : sessions.permissionGeneration();
        var expected = authorization.requireBound(sessions, operator, module, TradeOperation.BROWSE);
        return transactions.inTransaction(() -> {
            authorization.requireUnchangedSession(sessions, operator, expected, generation);
            authorization.requireBound(sessions, operator, module, TradeOperation.BROWSE);
            T result = query.get();
            authorization.requireUnchangedSession(sessions, operator, expected, generation);
            authorization.requireBound(sessions, operator, module, TradeOperation.BROWSE);
            if (permissions != sessions.permissionGeneration()) {
                throw new TradeAccessDeniedException("读取期间商贸授权已改变，请重新查询。");
            }
            return result;
        });
    }

    void require(long operator, TradeModule module) {
        authorization.requireBound(sessions, operator, module, TradeOperation.BROWSE);
    }
}
