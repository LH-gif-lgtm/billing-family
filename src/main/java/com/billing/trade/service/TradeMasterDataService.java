package com.billing.trade.service;

import com.billing.db.TxManager;
import com.billing.trade.audit.TradeAuditService;
import com.billing.trade.domain.FundAccount;
import com.billing.trade.domain.Goods;
import com.billing.trade.domain.Party;
import com.billing.trade.domain.Sku;
import com.billing.trade.domain.Unit;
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


    public long createUnit(String actor, String code, String name, int decimalPlaces) {
        return transactions.inTransaction(() -> {
            if (repository.findUnitByCode(code).isPresent()) {
                throw new com.billing.infra.BusinessException("单位编码已存在：" + code);
            }
            long id = repository.insertUnit(new Unit(0, code, name, decimalPlaces, "ACTIVE"));
            audit.recordSuccess(actor, "unit.create", "trade.masterdata",
                    "UNIT", Long.toString(id), null, null, Map.of("code", code));
            return id;
        });
    }

    public long createGoods(String actor, String code, String name, long unitId,
                            String spec, String barcode) {
        return transactions.inTransaction(() -> {
            if (repository.findGoodsByCode(code).isPresent()) {
                throw new com.billing.infra.BusinessException("商品编码已存在：" + code);
            }
            long goodsId = repository.insertGoods(new Goods(0, code, name, "GOODS",
                    unitId, 0, "ACTIVE", null));
            long skuId = repository.insertSku(new Sku(0, goodsId, code,
                    spec == null || spec.isBlank() ? null : spec, unitId, "ACTIVE"));
            repository.insertSkuUnit(skuId, unitId, 1, 1, true);
            if (barcode != null && !barcode.isBlank()) {
                repository.insertBarcode(skuId, barcode, unitId, true);
            }
            audit.recordSuccess(actor, "goods.create", "trade.masterdata",
                    "GOODS", Long.toString(goodsId), null, null,
                    Map.of("code", code, "skuId", Long.toString(skuId)));
            return goodsId;
        });
    }

    public long createParty(String actor, String code, String name, String role,
                            String contact, String phone, String address) {
        return transactions.inTransaction(() -> {
            if (repository.findPartyByCode(code).isPresent()) {
                throw new com.billing.infra.BusinessException("往来单位编码已存在：" + code);
            }
            long id = repository.insertParty(new Party(0, code, name, contact, phone,
                    address, null, "ACTIVE"));
            repository.addPartyRole(id, role);
            audit.recordSuccess(actor, "party.create", "trade.masterdata",
                    "PARTY", Long.toString(id), null, null,
                    Map.of("code", code, "role", role));
            return id;
        });
    }

    public long createFundAccount(String actor, String code, String name, String type,
                                  boolean defaultAccount) {
        return transactions.inTransaction(() -> {
            if (repository.findFundAccountByCode(code).isPresent()) {
                throw new com.billing.infra.BusinessException("资金账户编码已存在：" + code);
            }
            long id = repository.insertFundAccount(new FundAccount(0, code, name, type,
                    "CNY", defaultAccount, "ACTIVE", null));
            audit.recordSuccess(actor, "fund-account.create", "trade.masterdata",
                    "FUND_ACCOUNT", Long.toString(id), null, null,
                    Map.of("code", code, "type", type));
            return id;
        });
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
