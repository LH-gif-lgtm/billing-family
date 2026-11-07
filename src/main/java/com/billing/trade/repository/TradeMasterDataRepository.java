package com.billing.trade.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.infra.Formatters;
import com.billing.trade.domain.BusinessEntity;
import com.billing.trade.domain.FundAccount;
import com.billing.trade.domain.Goods;
import com.billing.trade.domain.Party;
import com.billing.trade.domain.Sku;
import com.billing.trade.domain.Unit;
import com.billing.trade.domain.UnitConversion;
import com.billing.trade.domain.Warehouse;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 商贸基础主数据访问。
 *
 * <p>本类不做事务提交：写操作必须由 Service 通过 {@code TxManager} 包裹。这样“主数据 + 业务事件 +
 * 审计”可以处于同一个事务，避免出现“主数据写了、审计没写”的半完成状态。
 *
 * <p>所有外部值都通过 {@link PreparedStatement} 参数绑定；每条 SQL 都直接写在 JDBC 调用点，
 * 不经过字符串拼接或运行时组装。
 */
public final class TradeMasterDataRepository {

    private final ConnectionManager connections;

    public TradeMasterDataRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    // =====================================================================
    // 经营主体（id 固定 1）
    // =====================================================================

    public void saveEntity(BusinessEntity entity) {
        String now = now();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_entity(id,name,base_currency,accounting_standard,fiscal_year_start_month,status,created_at,updated_at) VALUES(1,?,?,?,?,?,?,?) ON CONFLICT(id) DO UPDATE SET name=excluded.name,base_currency=excluded.base_currency,accounting_standard=excluded.accounting_standard,fiscal_year_start_month=excluded.fiscal_year_start_month,status=excluded.status,updated_at=excluded.updated_at")) {
            ps.setString(1, entity.name());
            ps.setString(2, entity.baseCurrency());
            ps.setString(3, entity.accountingStandard());
            ps.setInt(4, entity.fiscalYearStartMonth());
            ps.setString(5, entity.status());
            ps.setString(6, now);
            ps.setString(7, now);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw fail("保存经营主体", e);
        }
    }

    public Optional<BusinessEntity> entity() {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,name,base_currency,accounting_standard,fiscal_year_start_month,status FROM biz_entity WHERE id=1");
             ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) {
                return Optional.empty();
            }
            return Optional.of(new BusinessEntity(rs.getLong("id"), rs.getString("name"),
                    rs.getString("base_currency"), rs.getString("accounting_standard"),
                    rs.getInt("fiscal_year_start_month"), rs.getString("status")));
        } catch (SQLException e) {
            throw fail("读取经营主体", e);
        }
    }

    // =====================================================================
    // 仓库
    // =====================================================================

    public long insertWarehouse(Warehouse warehouse) {
        String now = now();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_warehouse(code,name,address,manager,phone,is_default,status,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?)")) {
            ps.setString(1, warehouse.code());
            ps.setString(2, warehouse.name());
            setNullable(ps, 3, warehouse.address());
            setNullable(ps, 4, warehouse.manager());
            setNullable(ps, 5, warehouse.phone());
            ps.setInt(6, warehouse.defaultWarehouse() ? 1 : 0);
            ps.setString(7, warehouse.status());
            ps.setString(8, now);
            ps.setString(9, now);
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw fail("新增仓库", e);
        }
    }

    public Optional<Warehouse> findWarehouseByCode(String code) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,code,name,address,manager,phone,is_default,status FROM biz_warehouse WHERE code=?")) {
            ps.setString(1, code);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapWarehouse(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw fail("查询仓库", e);
        }
    }

    public List<Warehouse> listWarehouses() {
        List<Warehouse> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,code,name,address,manager,phone,is_default,status FROM biz_warehouse ORDER BY id");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(mapWarehouse(rs));
            }
            return result;
        } catch (SQLException e) {
            throw fail("列出仓库", e);
        }
    }

    // =====================================================================
    // 计量单位与固定换算
    // =====================================================================

    public long insertUnit(Unit unit) {
        String now = now();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_unit(code,name,decimal_places,status,created_at,updated_at) VALUES(?,?,?,?,?,?)")) {
            ps.setString(1, unit.code());
            ps.setString(2, unit.name());
            ps.setInt(3, unit.decimalPlaces());
            ps.setString(4, unit.status());
            ps.setString(5, now);
            ps.setString(6, now);
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw fail("新增计量单位", e);
        }
    }

    public Optional<Unit> findUnitByCode(String code) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,code,name,decimal_places,status FROM biz_unit WHERE code=?")) {
            ps.setString(1, code);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(new Unit(rs.getLong("id"), rs.getString("code"),
                        rs.getString("name"), rs.getInt("decimal_places"),
                        rs.getString("status"))) : Optional.empty();
            }
        } catch (SQLException e) {
            throw fail("查询计量单位", e);
        }
    }

    public long insertConversion(UnitConversion conversion) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_unit_conversion(from_unit_id,to_unit_id,numerator,denominator,created_at) VALUES(?,?,?,?,?)")) {
            ps.setLong(1, conversion.fromUnitId());
            ps.setLong(2, conversion.toUnitId());
            ps.setLong(3, conversion.numerator());
            ps.setLong(4, conversion.denominator());
            ps.setString(5, now());
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw fail("新增单位换算", e);
        }
    }

    public Optional<UnitConversion> findConversion(long fromUnitId, long toUnitId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,from_unit_id,to_unit_id,numerator,denominator FROM biz_unit_conversion WHERE from_unit_id=? AND to_unit_id=?")) {
            ps.setLong(1, fromUnitId);
            ps.setLong(2, toUnitId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(new UnitConversion(rs.getLong("id"),
                        rs.getLong("from_unit_id"), rs.getLong("to_unit_id"),
                        rs.getLong("numerator"), rs.getLong("denominator"))) : Optional.empty();
            }
        } catch (SQLException e) {
            throw fail("查询单位换算", e);
        }
    }

    // =====================================================================
    // 商品 / SKU / 条码
    // =====================================================================

    public long insertGoods(Goods goods) {
        String now = now();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_goods(code,name,goods_type,base_unit_id,tax_rate_bp,status,remark,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?)")) {
            ps.setString(1, goods.code());
            ps.setString(2, goods.name());
            ps.setString(3, goods.goodsType());
            ps.setLong(4, goods.baseUnitId());
            ps.setInt(5, goods.taxRateBp());
            ps.setString(6, goods.status());
            setNullable(ps, 7, goods.remark());
            ps.setString(8, now);
            ps.setString(9, now);
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw fail("新增商品", e);
        }
    }

    public Optional<Goods> findGoodsByCode(String code) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,code,name,goods_type,base_unit_id,tax_rate_bp,status,remark FROM biz_goods WHERE code=?")) {
            ps.setString(1, code);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(new Goods(rs.getLong("id"), rs.getString("code"),
                        rs.getString("name"), rs.getString("goods_type"),
                        rs.getLong("base_unit_id"), rs.getInt("tax_rate_bp"),
                        rs.getString("status"), rs.getString("remark"))) : Optional.empty();
            }
        } catch (SQLException e) {
            throw fail("查询商品", e);
        }
    }

    public long insertSku(Sku sku) {
        String now = now();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_sku(goods_id,sku_code,spec,base_unit_id,status,created_at,updated_at) VALUES(?,?,?,?,?,?,?)")) {
            ps.setLong(1, sku.goodsId());
            ps.setString(2, sku.skuCode());
            setNullable(ps, 3, sku.spec());
            ps.setLong(4, sku.baseUnitId());
            ps.setString(5, sku.status());
            ps.setString(6, now);
            ps.setString(7, now);
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw fail("新增 SKU", e);
        }
    }

    public Optional<Sku> findSkuByCode(String skuCode) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,goods_id,sku_code,spec,base_unit_id,status FROM biz_sku WHERE sku_code=?")) {
            ps.setString(1, skuCode);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(new Sku(rs.getLong("id"), rs.getLong("goods_id"),
                        rs.getString("sku_code"), rs.getString("spec"),
                        rs.getLong("base_unit_id"), rs.getString("status"))) : Optional.empty();
            }
        } catch (SQLException e) {
            throw fail("查询 SKU", e);
        }
    }

    public long insertSkuUnit(long skuId, long unitId, long numerator, long denominator,
                              boolean baseUnit) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_sku_unit(sku_id,unit_id,numerator,denominator,is_base,created_at) VALUES(?,?,?,?,?,?)")) {
            ps.setLong(1, skuId);
            ps.setLong(2, unitId);
            ps.setLong(3, numerator);
            ps.setLong(4, denominator);
            ps.setInt(5, baseUnit ? 1 : 0);
            ps.setString(6, now());
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw fail("新增 SKU 单位", e);
        }
    }

    public long insertBarcode(long skuId, String barcode, Long unitId, boolean defaultBarcode) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_sku_barcode(sku_id,barcode,unit_id,is_default,created_at) VALUES(?,?,?,?,?)")) {
            ps.setLong(1, skuId);
            ps.setString(2, barcode);
            if (unitId == null) {
                ps.setNull(3, java.sql.Types.INTEGER);
            } else {
                ps.setLong(3, unitId);
            }
            ps.setInt(4, defaultBarcode ? 1 : 0);
            ps.setString(5, now());
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw fail("新增条码", e);
        }
    }

    // =====================================================================
    // 往来单位及角色
    // =====================================================================

    public long insertParty(Party party) {
        String now = now();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_party(code,name,contact,phone,address,tax_no,status,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?)")) {
            ps.setString(1, party.code());
            ps.setString(2, party.name());
            setNullable(ps, 3, party.contact());
            setNullable(ps, 4, party.phone());
            setNullable(ps, 5, party.address());
            setNullable(ps, 6, party.taxNo());
            ps.setString(7, party.status());
            ps.setString(8, now);
            ps.setString(9, now);
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw fail("新增往来单位", e);
        }
    }

    public void addPartyRole(long partyId, String role) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_party_role(party_id,role,created_at) VALUES(?,?,?)")) {
            ps.setLong(1, partyId);
            ps.setString(2, role);
            ps.setString(3, now());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw fail("新增往来单位角色", e);
        }
    }

    public Optional<Party> findPartyByCode(String code) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,code,name,contact,phone,address,tax_no,status FROM biz_party WHERE code=?")) {
            ps.setString(1, code);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(new Party(rs.getLong("id"), rs.getString("code"),
                        rs.getString("name"), rs.getString("contact"), rs.getString("phone"),
                        rs.getString("address"), rs.getString("tax_no"),
                        rs.getString("status"))) : Optional.empty();
            }
        } catch (SQLException e) {
            throw fail("查询往来单位", e);
        }
    }

    public Set<String> partyRoles(long partyId) {
        Set<String> roles = new LinkedHashSet<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT role FROM biz_party_role WHERE party_id=? ORDER BY role")) {
            ps.setLong(1, partyId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    roles.add(rs.getString(1));
                }
            }
            return roles;
        } catch (SQLException e) {
            throw fail("查询往来单位角色", e);
        }
    }

    // =====================================================================
    // 商贸资金账户
    // =====================================================================

    public long insertFundAccount(FundAccount account) {
        String now = now();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_fund_account(code,name,account_type,currency,is_default,status,remark,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?)")) {
            ps.setString(1, account.code());
            ps.setString(2, account.name());
            ps.setString(3, account.accountType());
            ps.setString(4, account.currency());
            ps.setInt(5, account.defaultAccount() ? 1 : 0);
            ps.setString(6, account.status());
            setNullable(ps, 7, account.remark());
            ps.setString(8, now);
            ps.setString(9, now);
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw fail("新增商贸资金账户", e);
        }
    }

    public java.util.List<FundAccount> fundAccounts() {
        java.util.List<FundAccount> result = new java.util.ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,code,name,account_type,currency,is_default,status,remark FROM biz_fund_account ORDER BY id");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(new FundAccount(rs.getLong("id"), rs.getString("code"),
                        rs.getString("name"), rs.getString("account_type"),
                        rs.getString("currency"), rs.getInt("is_default") == 1,
                        rs.getString("status"), rs.getString("remark")));
            }
            return result;
        } catch (SQLException e) {
            throw fail("列出商贸资金账户", e);
        }
    }

    public Optional<FundAccount> findFundAccountByCode(String code) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,code,name,account_type,currency,is_default,status,remark FROM biz_fund_account WHERE code=?")) {
            ps.setString(1, code);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(new FundAccount(rs.getLong("id"),
                        rs.getString("code"), rs.getString("name"), rs.getString("account_type"),
                        rs.getString("currency"), rs.getInt("is_default") == 1,
                        rs.getString("status"), rs.getString("remark"))) : Optional.empty();
            }
        } catch (SQLException e) {
            throw fail("查询商贸资金账户", e);
        }
    }

    public Optional<FundAccount> findFundAccountById(long id) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,code,name,account_type,currency,is_default,status,remark FROM biz_fund_account WHERE id=?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(new FundAccount(rs.getLong("id"),
                        rs.getString("code"), rs.getString("name"), rs.getString("account_type"),
                        rs.getString("currency"), rs.getInt("is_default") == 1,
                        rs.getString("status"), rs.getString("remark"))) : Optional.empty();
            }
        } catch (SQLException e) {
            throw fail("查询商贸资金账户", e);
        }
    }

    // =====================================================================
    // 只读列表（P4 UI）
    // =====================================================================

    public List<Goods> listGoods() {
        List<Goods> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement("SELECT id,code,name,goods_type,base_unit_id,tax_rate_bp,status,remark FROM biz_goods ORDER BY code")) {
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new Goods(rs.getLong("id"), rs.getString("code"),
                            rs.getString("name"), rs.getString("goods_type"),
                            rs.getLong("base_unit_id"), rs.getInt("tax_rate_bp"),
                            rs.getString("status"), rs.getString("remark")));
                }
            }
        } catch (SQLException e) {
            throw fail("列出商品", e);
        }
        return result;
    }

    public List<Sku> listSkus() {
        List<Sku> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement("SELECT id,goods_id,sku_code,spec,base_unit_id,status FROM biz_sku ORDER BY sku_code")) {
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new Sku(rs.getLong("id"), rs.getLong("goods_id"),
                            rs.getString("sku_code"), rs.getString("spec"),
                            rs.getLong("base_unit_id"), rs.getString("status")));
                }
            }
        } catch (SQLException e) {
            throw fail("列出SKU", e);
        }
        return result;
    }

    public List<Party> listParties() {
        List<Party> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement("SELECT id,code,name,contact,phone,address,tax_no,status FROM biz_party ORDER BY code")) {
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new Party(rs.getLong("id"), rs.getString("code"),
                            rs.getString("name"), rs.getString("contact"),
                            rs.getString("phone"), rs.getString("address"),
                            rs.getString("tax_no"), rs.getString("status")));
                }
            }
        } catch (SQLException e) {
            throw fail("列出往来单位", e);
        }
        return result;
    }

    public List<Party> listPartiesByRole(String role) {
        List<Party> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement("SELECT p.id,p.code,p.name,p.contact,p.phone,p.address,p.tax_no,p.status FROM biz_party p INNER JOIN biz_party_role r ON r.party_id=p.id WHERE r.role=? AND p.status='ACTIVE' ORDER BY p.code")) {
            ps.setString(1, role);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new Party(rs.getLong("id"), rs.getString("code"),
                            rs.getString("name"), rs.getString("contact"),
                            rs.getString("phone"), rs.getString("address"),
                            rs.getString("tax_no"), rs.getString("status")));
                }
            }
        } catch (SQLException e) {
            throw fail("列出往来角色", e);
        }
        return result;
    }

    public List<Unit> listUnits() {
        List<Unit> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement("SELECT id,code,name,decimal_places,status FROM biz_unit ORDER BY code")) {
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new Unit(rs.getLong("id"), rs.getString("code"),
                            rs.getString("name"), rs.getInt("decimal_places"),
                            rs.getString("status")));
                }
            }
        } catch (SQLException e) {
            throw fail("列出单位", e);
        }
        return result;
    }

    // =====================================================================
    // 内部工具
    // =====================================================================

    private Warehouse mapWarehouse(ResultSet rs) throws SQLException {
        return new Warehouse(rs.getLong("id"), rs.getString("code"), rs.getString("name"),
                rs.getString("address"), rs.getString("manager"), rs.getString("phone"),
                rs.getInt("is_default") == 1, rs.getString("status"));
    }

    private long lastInsertId() throws SQLException {
        try (Statement statement = connections.writeConnection().createStatement();
             ResultSet rs = statement.executeQuery("SELECT last_insert_rowid()")) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }

    private static void setNullable(PreparedStatement ps, int index, String value)
            throws SQLException {
        if (value == null) {
            ps.setNull(index, java.sql.Types.VARCHAR);
        } else {
            ps.setString(index, value);
        }
    }

    private static String now() {
        return Formatters.toDb(Formatters.now());
    }

    private static DbException fail(String action, SQLException failure) {
        return new DbException(action + "失败：" + failure.getMessage(), failure);
    }
}
