package com.billing.trade.service;

import com.billing.db.TxManager;
import com.billing.infra.BusinessException;
import com.billing.security.SecuritySession;
import com.billing.trade.audit.TradeAuditService;
import com.billing.trade.repository.TradeGoodsCategoryRepository;
import com.billing.trade.repository.TradeGoodsCategoryRepository.Category;
import com.billing.trade.repository.TradeMasterDataRepository;
import com.billing.trade.security.TradeAccessDeniedException;
import com.billing.trade.security.TradeAuthorizationService;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/** All entry points require a real current family session, including reads and reassignment. */
public final class TradeGoodsCategoryService {
    private final TradeGoodsCategoryRepository categories;
    private final TradeMasterDataRepository master;
    private final TradeAuthorizationService authorization;
    private final SecuritySession sessions;
    private final TxManager transactions;
    private final TradeAuditService audit;

    public TradeGoodsCategoryService(TradeGoodsCategoryRepository categories,
            TradeMasterDataRepository master, TradeAuthorizationService authorization,
            SecuritySession sessions, TxManager transactions, TradeAuditService audit) {
        this.categories = Objects.requireNonNull(categories);
        this.master = Objects.requireNonNull(master);
        this.authorization = Objects.requireNonNull(authorization);
        this.sessions = Objects.requireNonNull(sessions);
        this.transactions = Objects.requireNonNull(transactions);
        this.audit = Objects.requireNonNull(audit);
    }

    public List<Category> list(long actor, int offset, int limit) {
        return execute(actor, TradeOperation.BROWSE, () -> {
            if (offset < 0 || limit < 1 || limit > 100) { throw new BusinessException("分类分页范围无效。"); }
            return categories.list(offset, limit);
        });
    }

    public long create(long actor, String code, String name) {
        return execute(actor, TradeOperation.CREATE, () -> {
            String c = text(code, "分类编码", 40), n = text(name, "分类名称", 80);
            if (categories.duplicate(c, n, 0)) { throw new BusinessException("分类编码或名称已存在。"); }
            long id = categories.insert(c, n);
            record(actor, "create", id, Map.of("code", c, "name", n));
            return id;
        });
    }

    public void update(long actor, long id, String code, String name) {
        execute(actor, TradeOperation.EDIT, () -> {
            Category before = require(id);
            String c = text(code, "分类编码", 40), n = text(name, "分类名称", 80);
            if (categories.duplicate(c, n, id)) { throw new BusinessException("分类编码或名称已存在。"); }
            categories.update(id, c, n, before.status());
            record(actor, "update", id, Map.of("code", c, "name", n));
            return null;
        });
    }

    public void setActive(long actor, long id, boolean active) {
        execute(actor, TradeOperation.EDIT, () -> {
            Category before = require(id);
            categories.update(id, before.code(), before.name(), active ? "ACTIVE" : "INACTIVE");
            record(actor, "status", id, Map.of("active", active));
            return null;
        });
    }

    public void assign(long actor, long goods, Long category) {
        execute(actor, TradeOperation.EDIT, () -> {
            master.findGoodsById(goods).orElseThrow(() -> new BusinessException("商品不存在。"));
            if (category != null && !"ACTIVE".equals(require(category).status())) {
                throw new BusinessException("停用分类不能用于新的商品分配。");
            }
            categories.assign(goods, category);
            audit.recordSuccess("operator:" + actor, "goods.category.assign", "trade.masterdata",
                    "GOODS", Long.toString(goods), null, null,
                    Map.of("categoryId", category == null ? "UNCLASSIFIED" : category));
            return null;
        });
    }

    private Category require(long id) {
        return categories.find(id).orElseThrow(() -> new BusinessException("商品分类不存在。"));
    }

    private <T> T execute(long actor, TradeOperation operation, Supplier<T> work) {
        try {
            long generation = sessions.generation();
            var expected = authorization.requireBound(sessions, actor, TradeModule.MASTER_DATA, operation);
            return transactions.inTransaction(() -> {
                authorization.requireUnchangedSession(sessions, actor, expected, generation);
                authorization.requireBound(sessions, actor, TradeModule.MASTER_DATA, operation);
                T result = work.get();
                authorization.requireUnchangedSession(sessions, actor, expected, generation);
                authorization.requireBound(sessions, actor, TradeModule.MASTER_DATA, operation);
                return result;
            });
        } catch (TradeAccessDeniedException denied) {
            var context = sessions.currentOrNull();
            audit.recordFailure(context == null ? "unauthenticated" : "identity:" + context.identityId(),
                    "goods.category.denied", "trade.security", "TRADE_OPERATOR", Long.toString(actor),
                    null, null, "DENIED", "身份或分类维护权限不足", Map.of("operation", operation.name()));
            throw denied;
        }
    }

    private void record(long actor, String action, long category, Map<String, ?> changes) {
        audit.recordSuccess("operator:" + actor, "goods.category." + action, "trade.masterdata",
                "GOODS_CATEGORY", Long.toString(category), null, null, changes);
    }

    private static String text(String value, String label, int max) {
        if (value == null || value.isBlank() || value.strip().length() > max) {
            throw new BusinessException(label + "必须为 1–" + max + " 字符。");
        }
        return value.strip();
    }
}
