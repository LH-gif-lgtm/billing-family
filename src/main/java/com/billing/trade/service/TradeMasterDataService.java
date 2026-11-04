package com.billing.trade.service;

import com.billing.db.TxManager;
import com.billing.trade.audit.TradeAuditService;
import com.billing.trade.domain.Warehouse;
import com.billing.trade.repository.TradeMasterDataRepository;
import java.util.Map;
import java.util.Objects;

/**
 * 商贸主数据最小服务：演示“主数据写入 + 业务事件 + 审计”同一事务。
 *
 * <p>P1-V3 只提供仓库创建这一条垂直路径，验证事务与审计接线；完整商品/客户/权限服务属于 P2。
 */
public final class TradeMasterDataService {

    private final TradeMasterDataRepository repository;
    private final TxManager transactions;
    private final TradeAuditService audit;

    public TradeMasterDataService(TradeMasterDataRepository repository, TxManager transactions,
                                  TradeAuditService audit) {
        this.repository = Objects.requireNonNull(repository);
        this.transactions = Objects.requireNonNull(transactions);
        this.audit = Objects.requireNonNull(audit);
    }

    public long createWarehouse(String actor, String code, String name, String address,
                                boolean defaultWarehouse) {
        return transactions.inTransaction(() -> {
            long id = repository.insertWarehouse(new Warehouse(0, code, name, address,
                    null, null, defaultWarehouse, "ACTIVE"));
            audit.recordSuccess(actor, "warehouse.create", "trade.masterdata",
                    "WAREHOUSE", Long.toString(id), null, null,
                    Map.of("code", code, "name", name,
                            "default", Boolean.toString(defaultWarehouse)));
            return id;
        });
    }
}
