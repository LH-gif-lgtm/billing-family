package com.billing.service;

import com.billing.domain.TxnQuery;
import com.billing.domain.TxnView;
import com.billing.security.AccessContext;
import java.nio.file.Path;
import java.util.List;

/** Exports only rows returned by the authorization-aware query boundary. */
public final class AuthorizedExportService {
    private final AuthorizedFinanceQueryService queries;
    private final ExportService writer;

    public AuthorizedExportService(AuthorizedFinanceQueryService queries, ExportService writer) {
        this.queries = queries;
        this.writer = writer;
    }

    public ExportService.ExportResult exportCsv(AccessContext actor, TxnQuery query, Path directory) {
        List<TxnView> rows = queries.exportTransactions(actor, query, ExportService.MAX_ROWS);
        boolean truncated = queries.countTransactions(actor, query) > ExportService.MAX_ROWS;
        return writer.writeCsv(query, directory, rows, truncated);
    }

    public ExportService.ExportResult exportXlsx(AccessContext actor, TxnQuery query, Path directory) {
        List<TxnView> rows = queries.exportTransactions(actor, query, ExportService.MAX_ROWS);
        boolean truncated = queries.countTransactions(actor, query) > ExportService.MAX_ROWS;
        return writer.writeXlsx(query, directory, rows, truncated);
    }
}
