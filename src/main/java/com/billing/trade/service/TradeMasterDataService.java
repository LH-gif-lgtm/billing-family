package com.billing.trade.service;

import com.billing.db.TxManager;
import com.billing.infra.BusinessException;
import com.billing.trade.audit.TradeAuditService;
import com.billing.trade.domain.FundAccount;
import com.billing.trade.domain.Goods;
import com.billing.trade.domain.Party;
import com.billing.trade.domain.Sku;
import com.billing.trade.domain.Unit;
import com.billing.trade.domain.Warehouse;
import com.billing.trade.repository.TradeMasterDataRepository;
import java.util.List;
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
        String normalizedCode = text(code, "单位编码");
        String normalizedName = text(name, "单位名称");
        requireDecimals(decimalPlaces);
        return transactions.inTransaction(() -> {
            if (repository.findUnitByCode(normalizedCode).isPresent()) {
                throw new BusinessException("单位编码已存在：" + normalizedCode);
            }
            long id = repository.insertUnit(new Unit(0, normalizedCode, normalizedName,
                    decimalPlaces, "ACTIVE"));
            audit.recordSuccess(actor, "unit.create", "trade.masterdata",
                    "UNIT", Long.toString(id), null, null,
                    Map.of("code", normalizedCode, "name", normalizedName,
                            "decimalPlaces", Integer.toString(decimalPlaces)));
            return id;
        });
    }

    public long createGoods(String actor, String code, String name, long unitId,
                            String spec, String barcode) {
        String normalizedCode = text(code, "商品编码");
        String normalizedName = text(name, "商品名称");
        repository.findUnitById(unitId)
                .orElseThrow(() -> new BusinessException("计量单位不存在。"));
        String normalizedSpec = optional(spec);
        String normalizedBarcode = optional(barcode);
        return transactions.inTransaction(() -> {
            if (repository.findGoodsByCode(normalizedCode).isPresent()) {
                throw new BusinessException("商品编码已存在：" + normalizedCode);
            }
            if (repository.findSkuByCode(normalizedCode).isPresent()) {
                throw new BusinessException("SKU 编码已存在：" + normalizedCode);
            }
            long goodsId = repository.insertGoods(new Goods(0, normalizedCode, normalizedName,
                    "GOODS", unitId, 0, "ACTIVE", null));
            long skuId = repository.insertSku(new Sku(0, goodsId, normalizedCode,
                    normalizedSpec, unitId, "ACTIVE"));
            repository.insertSkuUnit(skuId, unitId, 1, 1, true);
            if (normalizedBarcode != null) {
                repository.insertBarcode(skuId, normalizedBarcode, unitId, true);
            }
            audit.recordSuccess(actor, "goods.create", "trade.masterdata",
                    "GOODS", Long.toString(goodsId), null, null,
                    Map.of("code", normalizedCode, "skuId", Long.toString(skuId)));
            return goodsId;
        });
    }

    public long createParty(String actor, String code, String name, String role,
                            String contact, String phone, String address) {
        String normalizedCode = text(code, "往来单位编码");
        String normalizedName = text(name, "往来单位名称");
        String normalizedRole = role(role);
        String normalizedContact = optional(contact);
        String normalizedPhone = optional(phone);
        String normalizedAddress = optional(address);
        return transactions.inTransaction(() -> {
            if (repository.findPartyByCode(normalizedCode).isPresent()) {
                throw new BusinessException("往来单位编码已存在：" + normalizedCode);
            }
            long id = repository.insertParty(new Party(0, normalizedCode, normalizedName,
                    normalizedContact, normalizedPhone, normalizedAddress, null, "ACTIVE"));
            if ("BOTH".equals(normalizedRole)) {
                repository.addPartyRole(id, "SUPPLIER");
                repository.addPartyRole(id, "CUSTOMER");
            } else {
                repository.addPartyRole(id, normalizedRole);
            }
            audit.recordSuccess(actor, "party.create", "trade.masterdata",
                    "PARTY", Long.toString(id), null, null,
                    Map.of("code", normalizedCode, "role", normalizedRole));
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
        String normalizedCode = text(code, "仓库编码");
        String normalizedName = text(name, "仓库名称");
        String normalizedAddress = optional(address);
        return transactions.inTransaction(() -> {
            if (repository.findWarehouseByCode(normalizedCode).isPresent()) {
                throw new BusinessException("仓库编码已存在：" + normalizedCode);
            }
            long id = repository.insertWarehouse(new Warehouse(0, normalizedCode, normalizedName,
                    normalizedAddress, null, null, defaultWarehouse, "ACTIVE"));
            audit.recordSuccess(actor, "warehouse.create", "trade.masterdata",
                    "WAREHOUSE", Long.toString(id), null, null,
                    Map.of("code", normalizedCode, "name", normalizedName,
                            "default", Boolean.toString(defaultWarehouse)));
            return id;
        });
    }

    // =====================================================================
    // 详情、编辑、停用（P4-R1-CLOSURE-R2）
    // =====================================================================

    public void updateUnit(String actor, long id, String code, String name, int decimalPlaces) {
        String normalizedCode = text(code, "单位编码");
        String normalizedName = text(name, "单位名称");
        requireDecimals(decimalPlaces);
        transactions.inTransaction(() -> {
            Unit before = repository.findUnitById(id)
                    .orElseThrow(() -> new BusinessException("计量单位不存在。"));
            repository.findUnitByCode(normalizedCode)
                    .filter(other -> other.id() != id)
                    .ifPresent(other -> {
                        throw new BusinessException("单位编码已存在：" + normalizedCode);
                    });
            repository.updateUnit(id, normalizedCode, normalizedName, decimalPlaces);
            audit.recordSuccess(actor, "unit.update", "trade.masterdata",
                    "UNIT", Long.toString(id), null, null,
                    Map.of("beforeCode", before.code(), "afterCode", normalizedCode,
                            "afterName", normalizedName,
                            "afterDecimalPlaces", Integer.toString(decimalPlaces)));
            return null;
        });
    }

    public void updateGoods(String actor, long id, String code, String name, int taxRateBp,
                            String remark) {
        String normalizedCode = text(code, "商品编码");
        String normalizedName = text(name, "商品名称");
        if (taxRateBp < 0 || taxRateBp > 10000) {
            throw new BusinessException("税率必须在 0–10000 个基点之间。");
        }
        String normalizedRemark = optional(remark);
        transactions.inTransaction(() -> {
            Goods before = repository.findGoodsById(id)
                    .orElseThrow(() -> new BusinessException("商品不存在。"));
            repository.findGoodsByCode(normalizedCode)
                    .filter(other -> other.id() != id)
                    .ifPresent(other -> {
                        throw new BusinessException("商品编码已存在：" + normalizedCode);
                    });
            repository.updateGoods(id, normalizedCode, normalizedName, taxRateBp,
                    normalizedRemark);
            audit.recordSuccess(actor, "goods.update", "trade.masterdata",
                    "GOODS", Long.toString(id), null, null,
                    Map.of("beforeCode", before.code(), "afterCode", normalizedCode,
                            "afterName", normalizedName));
            return null;
        });
    }

    public void updateSku(String actor, long id, String skuCode, String spec) {
        String normalizedCode = text(skuCode, "SKU 编码");
        String normalizedSpec = optional(spec);
        transactions.inTransaction(() -> {
            Sku before = repository.findSkuById(id)
                    .orElseThrow(() -> new BusinessException("SKU 不存在。"));
            repository.findSkuByCode(normalizedCode)
                    .filter(other -> other.id() != id)
                    .ifPresent(other -> {
                        throw new BusinessException("SKU 编码已存在：" + normalizedCode);
                    });
            repository.updateSku(id, normalizedCode, normalizedSpec);
            audit.recordSuccess(actor, "sku.update", "trade.masterdata",
                    "SKU", Long.toString(id), null, null,
                    Map.of("beforeCode", before.skuCode(), "afterCode", normalizedCode));
            return null;
        });
    }

    public void updateParty(String actor, long id, String code, String name, String contact,
                            String phone, String address, String taxNo) {
        String normalizedCode = text(code, "往来单位编码");
        String normalizedName = text(name, "往来单位名称");
        String normalizedContact = optional(contact);
        String normalizedPhone = optional(phone);
        String normalizedAddress = optional(address);
        String normalizedTaxNo = optional(taxNo);
        transactions.inTransaction(() -> {
            Party before = repository.findPartyById(id)
                    .orElseThrow(() -> new BusinessException("往来单位不存在。"));
            repository.findPartyByCode(normalizedCode)
                    .filter(other -> other.id() != id)
                    .ifPresent(other -> {
                        throw new BusinessException("往来单位编码已存在：" + normalizedCode);
                    });
            repository.updateParty(id, normalizedCode, normalizedName, normalizedContact,
                    normalizedPhone, normalizedAddress, normalizedTaxNo);
            audit.recordSuccess(actor, "party.update", "trade.masterdata",
                    "PARTY", Long.toString(id), null, null,
                    Map.of("beforeCode", before.code(), "afterCode", normalizedCode,
                            "afterName", normalizedName));
            return null;
        });
    }

    public void updateWarehouse(String actor, long id, String code, String name, String address,
                                String manager, String phone) {
        String normalizedCode = text(code, "仓库编码");
        String normalizedName = text(name, "仓库名称");
        String normalizedAddress = optional(address);
        String normalizedManager = optional(manager);
        String normalizedPhone = optional(phone);
        transactions.inTransaction(() -> {
            Warehouse before = repository.findWarehouseById(id)
                    .orElseThrow(() -> new BusinessException("仓库不存在。"));
            repository.findWarehouseByCode(normalizedCode)
                    .filter(other -> other.id() != id)
                    .ifPresent(other -> {
                        throw new BusinessException("仓库编码已存在：" + normalizedCode);
                    });
            repository.updateWarehouse(id, normalizedCode, normalizedName, normalizedAddress,
                    normalizedManager, normalizedPhone);
            audit.recordSuccess(actor, "warehouse.update", "trade.masterdata",
                    "WAREHOUSE", Long.toString(id), null, null,
                    Map.of("beforeCode", before.code(), "afterCode", normalizedCode,
                            "afterName", normalizedName));
            return null;
        });
    }

    public void setUnitStatus(String actor, long id, String status) {
        String normalized = status(status);
        transactions.inTransaction(() -> {
            Unit before = repository.findUnitById(id)
                    .orElseThrow(() -> new BusinessException("计量单位不存在。"));
            requireDifferentStatus(before.status(), normalized);
            repository.setUnitStatus(id, normalized);
            auditStatus(actor, "unit.status", "UNIT", id, before.status(), normalized);
            return null;
        });
    }

    public void setGoodsStatus(String actor, long id, String status) {
        String normalized = status(status);
        transactions.inTransaction(() -> {
            Goods before = repository.findGoodsById(id)
                    .orElseThrow(() -> new BusinessException("商品不存在。"));
            requireDifferentStatus(before.status(), normalized);
            repository.setGoodsStatus(id, normalized);
            auditStatus(actor, "goods.status", "GOODS", id, before.status(), normalized);
            return null;
        });
    }

    public void setSkuStatus(String actor, long id, String status) {
        String normalized = status(status);
        transactions.inTransaction(() -> {
            Sku before = repository.findSkuById(id)
                    .orElseThrow(() -> new BusinessException("SKU 不存在。"));
            requireDifferentStatus(before.status(), normalized);
            repository.setSkuStatus(id, normalized);
            auditStatus(actor, "sku.status", "SKU", id, before.status(), normalized);
            return null;
        });
    }

    public void setPartyStatus(String actor, long id, String status) {
        String normalized = status(status);
        transactions.inTransaction(() -> {
            Party before = repository.findPartyById(id)
                    .orElseThrow(() -> new BusinessException("往来单位不存在。"));
            requireDifferentStatus(before.status(), normalized);
            repository.setPartyStatus(id, normalized);
            auditStatus(actor, "party.status", "PARTY", id, before.status(), normalized);
            return null;
        });
    }

    public void setWarehouseStatus(String actor, long id, String status) {
        String normalized = status(status);
        transactions.inTransaction(() -> {
            Warehouse before = repository.findWarehouseById(id)
                    .orElseThrow(() -> new BusinessException("仓库不存在。"));
            requireDifferentStatus(before.status(), normalized);
            repository.setWarehouseStatus(id, normalized);
            auditStatus(actor, "warehouse.status", "WAREHOUSE", id, before.status(), normalized);
            return null;
        });
    }

    public List<Unit> units() {
        return repository.listUnits();
    }

    private void auditStatus(String actor, String action, String objectType, long id,
                             String before, String after) {
        audit.recordSuccess(actor, action, "trade.masterdata", objectType, Long.toString(id),
                null, null, Map.of("beforeStatus", before, "afterStatus", after));
    }

    private static void requireDifferentStatus(String before, String after) {
        if (before.equals(after)) {
            throw new BusinessException("当前已经是" + after + "状态。");
        }
    }

    private static void requireDecimals(int decimalPlaces) {
        if (decimalPlaces < 0 || decimalPlaces > 6) {
            throw new BusinessException("计量单位小数位必须在 0–6 之间。");
        }
    }

    private static String status(String value) {
        if (!"ACTIVE".equals(value) && !"INACTIVE".equals(value)) {
            throw new BusinessException("状态只能是 ACTIVE 或 INACTIVE。");
        }
        return value;
    }

    private static String role(String value) {
        if (!"SUPPLIER".equals(value) && !"CUSTOMER".equals(value)
                && !"BOTH".equals(value)) {
            throw new BusinessException("往来单位角色只能是 SUPPLIER、CUSTOMER 或 BOTH。");
        }
        return value;
    }

    private static String text(String value, String label) {
        if (value == null || value.isBlank()) {
            throw new BusinessException(label + "不能为空。");
        }
        String trimmed = value.strip();
        if (trimmed.length() > 60) {
            throw new BusinessException(label + "不能超过 60 个字符。");
        }
        return trimmed;
    }

    private static String optional(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
