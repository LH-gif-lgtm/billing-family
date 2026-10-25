package com.billing.service;

import com.billing.domain.PageResult;
import com.billing.domain.AuthorizedTxnView;
import com.billing.domain.AnalysisRevision;
import com.billing.domain.SecuredResourceType;
import com.billing.domain.TxnQuery;
import com.billing.domain.TxnView;
import com.billing.repository.AuthorizedTxnRepository;
import com.billing.security.AccessContext;
import com.billing.security.AccessControlService;
import com.billing.security.AuthenticationService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

/** Trusted read boundary used by desktop UI and future LAN endpoints. */
public final class AuthorizedFinanceQueryService {
    private final AuthorizedTxnRepository transactions;
    private final AuthenticationService authentication;
    private final AccessControlService accessControl;
    private final Clock clock;

    public AuthorizedFinanceQueryService(AuthorizedTxnRepository transactions,
            AuthenticationService authentication, AccessControlService accessControl, Clock clock) {
        this.transactions = transactions;
        this.authentication = authentication;
        this.accessControl = accessControl;
        this.clock = clock;
    }

    public PageResult<TxnView> searchTransactions(AccessContext actor, TxnQuery query) {
        authentication.requireActiveSession(actor);
        return transactions.search(actor, query, now());
    }

    public long countTransactions(AccessContext actor, TxnQuery query) {
        authentication.requireActiveSession(actor);
        return transactions.count(actor, query, now());
    }

    public AnalysisRevision analysisRevision(AccessContext actor) {
        authentication.requireActiveSession(actor);
        return transactions.analysisRevision();
    }

    public List<TxnView> exportTransactions(AccessContext actor, TxnQuery query, int maxRows) {
        authentication.requireActiveSession(actor);
        return transactions.fetchAll(actor, query, now(), maxRows);
    }

    /** Authorized analysis input including security ownership; never returns an unfiltered row. */
    public List<AuthorizedTxnView> analysisTransactions(AccessContext actor, TxnQuery query,
            int maxRows) {
        authentication.requireActiveSession(actor);
        return transactions.fetchAllWithOwner(actor, query, now(), maxRows);
    }

    public TxnView transactionDetail(AccessContext actor, long transactionId) {
        authentication.requireActiveSession(actor);
        accessControl.requireView(actor, SecuredResourceType.TXN, transactionId);
        return transactions.findById(actor, transactionId, now())
                .orElseThrow(com.billing.security.AccessDeniedException::new);
    }

    private LocalDateTime now() { return LocalDateTime.now(clock).withNano(0); }
}
