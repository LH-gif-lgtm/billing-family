package com.billing.service;

import com.billing.db.TxManager;
import com.billing.domain.ActiveStatus;
import com.billing.domain.AuditAction;
import com.billing.domain.AuditLog;
import com.billing.domain.Category;
import com.billing.domain.CategoryType;
import com.billing.infra.BusinessException;
import com.billing.repository.CategoryRepository;
import com.billing.repository.TxnRepository;
import com.billing.security.AccessContext;
import com.billing.security.AccessDeniedException;
import com.billing.security.AuthenticationService;
import com.billing.security.SecuritySession;
import com.billing.service.validation.ValidationResult;
import com.billing.service.validation.Validators;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 分类业务：两级树维护、停用与恢复、名称解析、影响面提示。
 *
 * <p>核心防呆（G-22）：<b>有历史的分类只能停用，不能删除</b>。停用后历史账单与统计完全不受影响，
 * 只是不能再被新账单选择。系统分类（「其他」「余额调整」）连改名与停用都不允许（BR-507）——
 * 因为它们承担着"兜底"与"不计入统计"的语义，改动会让既有数据的解释失效。
 *
 * <p>停用一级分类时默认<b>连同子分类一起停用</b>（BR-506）：否则会出现"父分类已停用、子分类仍可选"
 * 的中间状态，用户看到的选择器会与分类树不一致。
 */
public final class CategoryService {

    private static final Logger log = LoggerFactory.getLogger(CategoryService.class);

    private final CategoryRepository categories;
    private final TxnRepository txns;
    private final TxManager transactions;
    private final AuditService audit;
    private final SecuritySession securitySession;
    private final AuthenticationService authentication;

    public CategoryService(CategoryRepository categories, TxnRepository txns, TxManager transactions,
                           AuditService audit, SecuritySession securitySession,
                           AuthenticationService authentication) {
        this.categories = categories;
        this.txns = txns;
        this.transactions = transactions;
        this.audit = audit;
        this.securitySession = securitySession;
        this.authentication = authentication;
    }

    /**
     * 分类写操作的角色边界（PERM-P0-CATEGORY-01）。
     *
     * <p>V2 只有家庭身份模式：缺失会话不是匿名/单机写入授权。
     * 默认分类由迁移 SQL 初始化，不经此用户操作入口。
     */
    private WriteIdentity requireCategoryWriter() {
        long generation = securitySession.generation();
        AccessContext current = securitySession.requireCurrent();
        if (!current.role().canWrite()) {
            throw new AccessDeniedException();
        }
        WriteIdentity identity = new WriteIdentity(current, generation);
        requireSameWriter(identity);
        return identity;
    }

    private record WriteIdentity(AccessContext context, long generation) { }

    private void requireSameWriter(WriteIdentity identity) {
        if (securitySession.generation() != identity.generation()
                || !identity.context().equals(securitySession.currentOrNull())) {
            throw new AccessDeniedException();
        }
        authentication.requireActiveSession(identity.context());
        // 当前角色也可能已被管理操作调整，不能仅依赖登录时的角色快照。
        if (authentication.identities().stream().noneMatch(member ->
                member.id() == identity.context().identityId() && member.role().canWrite())) {
            throw new AccessDeniedException();
        }
    }

    private <T> T write(WriteIdentity identity, Supplier<T> operation) {
        return transactions.inTransaction(() -> {
            // 排队等待写锁后复查原身份，不能借用切换后的新身份继续旧操作。
            requireSameWriter(identity);
            T result = operation.get();
            requireSameWriter(identity);
            return result;
        });
    }

    /** 新建分类的命令。 */
    public record CreateCommand(String name, CategoryType type, Long parentId, String icon) {
    }

    /**
     * 新建分类（一级或二级，由 {@code parentId} 决定）。
     *
     * <p>同名分类已存在但已停用时，不直接创建，而是提示"是否恢复使用"（BR-503）：
     * 这既符合唯一索引的约束，也避免了分类树里出现两个同名节点。
     */
    public long create(CreateCommand command) {
        WriteIdentity identity = requireCategoryWriter();
        ValidationResult validation = new ValidationResult();
        Validators.name(validation, command.name(), "分类名称");
        if (command.type() == null) {
            validation.reject("type", "请选择分类类型");
        }
        validation.throwIfInvalid();

        String name = command.name().strip();
        Long parentId = command.parentId();
        if (parentId != null) {
            Category parent = require(parentId);
            if (!parent.isRoot()) {
                throw new BusinessException("分类最多两级，不能挂在二级分类下。",
                        "请选择它的一级分类作为父级。");
            }
            if (parent.type() != command.type()) {
                throw new BusinessException(String.format("「%s」是%s分类，不能在其下新建%s分类。",
                        parent.name(), parent.type().label(), command.type().label()));
            }
        }

        Optional<Category> existing = categories.findByNameAndParent(name, command.type(), parentId);
        if (existing.isPresent()) {
            Category other = existing.get();
            if (other.isActive()) {
                throw new BusinessException(String.format("同一层级下已经有「%s」了。", name),
                        "请换一个名称，或直接使用已有的分类。");
            }
            throw new BusinessException(String.format("「%s」已存在但处于停用状态。", name),
                    "可以直接恢复使用它，而不必新建一个同名分类。");
        }

        Category toInsert = parentId == null
                ? Category.root(name, command.type())
                : Category.child(name, command.type(), parentId);
        if (command.icon() != null && !command.icon().isBlank()) {
            toInsert = new Category(null, name, command.type(), toInsert.parentId(), toInsert.level(),
                    ActiveStatus.ACTIVE, false, false, false, 0, command.icon().strip(), null, null);
        }
        Category finalCategory = toInsert;
        return write(identity, () -> {
            long id = categories.insert(finalCategory);
            audit.success(identity.context(), AuditAction.CATEGORY_CREATE, AuditLog.TargetType.CATEGORY, id,
                    Map.of("name", name, "type", command.type().dbValue(),
                            "parentId", parentId == null ? "" : parentId.toString()));
            return id;
        });
    }

    /** 改名或调整排序/图标（父级与类型不可改：那会让历史账单错位）。 */
    public void update(long categoryId, String newName, int sortOrder, String icon) {
        WriteIdentity identity = requireCategoryWriter();
        Category existing = require(categoryId);
        ensureNotProtected(existing, "修改");

        ValidationResult validation = new ValidationResult();
        Validators.name(validation, newName, "分类名称");
        validation.throwIfInvalid();

        String name = newName.strip();
        if (!name.equals(existing.name())) {
            Optional<Category> clash = categories.findByNameAndParent(name, existing.type(),
                    existing.parentId());
            if (clash.isPresent() && !clash.get().id().equals(categoryId)) {
                throw new BusinessException(String.format("同一层级下已经有「%s」了。", name),
                        "请换一个名称。");
            }
        }
        Category updated = new Category(existing.id(), name, existing.type(), existing.parentId(),
                existing.level(), existing.status(), existing.excludeFromStats(), existing.isSystem(),
                existing.isHidden(), sortOrder, icon, existing.createdAt(), existing.updatedAt());
        write(identity, () -> {
            categories.update(updated);
            audit.success(identity.context(), AuditAction.CATEGORY_UPDATE, AuditLog.TargetType.CATEGORY, categoryId,
                    Map.of("name", existing.name(), "sortOrder", existing.sortOrder()),
                    Map.of("name", updated.name(), "sortOrder", updated.sortOrder()));
            return null;
        });
    }

    /**
     * 停用分类（一级分类会连同子分类一起停用）。
     *
     * @return 实际停用的分类数量（用于界面提示"已停用 6 个分类"）
     */
    public int deactivate(long categoryId) {
        WriteIdentity identity = requireCategoryWriter();
        Category existing = require(categoryId);
        ensureNotProtected(existing, "停用");
        if (!existing.isActive()) {
            throw new BusinessException("该分类已经是停用状态。");
        }
        List<Category> children = existing.isRoot() ? categories.findChildren(categoryId) : List.of();
        List<Category> toDeactivate = new ArrayList<>();
        toDeactivate.add(existing);
        children.stream().filter(Category::isActive).forEach(toDeactivate::add);

        long references = txns.countByCategoryIncludingChildren(categoryId);
        write(identity, () -> {
            for (Category category : toDeactivate) {
                categories.update(category.withStatus(ActiveStatus.INACTIVE));
                audit.success(identity.context(), AuditAction.CATEGORY_DEACTIVATE, AuditLog.TargetType.CATEGORY,
                        category.id(),
                        Map.of("name", category.name(), "status", ActiveStatus.ACTIVE.dbValue()),
                        Map.of("name", category.name(), "status", ActiveStatus.INACTIVE.dbValue(),
                                "affectedTransactions", references));
            }
            return null;
        });
        log.info("已停用分类 {}（含 {} 个子分类），涉及 {} 笔历史账单（历史统计不受影响）",
                existing.name(), toDeactivate.size() - 1, references);
        return toDeactivate.size();
    }

    /** 恢复（启用）分类；一级分类会连同子分类一起恢复。 */
    public int activate(long categoryId) {
        WriteIdentity identity = requireCategoryWriter();
        Category existing = require(categoryId);
        if (existing.isActive()) {
            throw new BusinessException("该分类已经是启用状态。");
        }
        if (existing.parentId() != null) {
            Category parent = require(existing.parentId());
            if (!parent.isActive()) {
                throw new BusinessException(String.format("父分类「%s」还处于停用状态，无法单独启用子分类。",
                        parent.name()), "请先恢复父分类。");
            }
        }
        List<Category> children = existing.isRoot() ? categories.findChildren(categoryId) : List.of();
        List<Category> toActivate = new ArrayList<>();
        toActivate.add(existing);
        children.stream().filter(c -> !c.isActive()).forEach(toActivate::add);

        write(identity, () -> {
            for (Category category : toActivate) {
                categories.update(category.withStatus(ActiveStatus.ACTIVE));
                audit.success(identity.context(), AuditAction.CATEGORY_ACTIVATE, AuditLog.TargetType.CATEGORY,
                        category.id(), Map.of("name", category.name(), "status", "INACTIVE"),
                        Map.of("name", category.name(), "status", "ACTIVE"));
            }
            return null;
        });
        return toActivate.size();
    }

    /** 调整排序（拖动后由界面调用；同一次拖动会连续调用多次）。 */
    public void updateSortOrder(long categoryId, int sortOrder) {
        WriteIdentity identity = requireCategoryWriter();
        require(categoryId);
        write(identity, () -> {
            categories.updateSortOrder(categoryId, sortOrder);
            return null;
        });
    }

    // =====================================================================
    // 查询
    // =====================================================================

    /** 记账可选的分类（启用中且未隐藏）。 */
    public List<Category> listSelectable(CategoryType type) {
        return categories.findSelectable(type);
    }

    /** 指定类型的全部分类（含停用，界面会标注）。 */
    public List<Category> listByType(CategoryType type) {
        return categories.findByType(type);
    }

    /** 全部分类（按"类型 → 父级 → 层级"排序，便于渲染两级树）。 */
    public List<Category> listAll() {
        return categories.findAll();
    }

    public Category require(long categoryId) {
        return categories.findById(categoryId)
                .orElseThrow(() -> new BusinessException("找不到该分类，可能已被删除。", "请刷新列表后重试。"));
    }

    /**
     * 按名称解析分类（导入时把文件里的分类名映射成 id）。
     *
     * <p>匹配顺序：先匹配分类名，再匹配"父 / 子"形式的路径名（用户表格里常见的写法）。
     * 找不到时返回空，由导入流程决定"归入「其他」并给出警告"（BR-906），
     * 而不是在这里擅自新建分类——导入阶段静默创建分类会让分类树逐渐失控。
     */
    public Optional<Category> resolveByName(String name, CategoryType type) {
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        String wanted = name.strip();
        List<Category> all = categories.findByType(type);
        Optional<Category> byName = all.stream()
                .filter(c -> c.name().equals(wanted))
                .findFirst();
        if (byName.isPresent()) {
            return byName;
        }
        return all.stream()
                .filter(c -> pathOf(all, c).equals(wanted))
                .findFirst();
    }

    /** 分类在"父 / 子"形式下的路径名。 */
    public String pathOf(long categoryId) {
        Category category = require(categoryId);
        if (category.parentId() == null) {
            return category.name();
        }
        return categories.findById(category.parentId())
                .map(parent -> parent.name() + " / " + category.name())
                .orElse(category.name());
    }

    /** 该分类（含子分类）被多少笔账单引用（停用前的影响面提示）。 */
    public long referenceCount(long categoryId) {
        return txns.countByCategoryIncludingChildren(categoryId);
    }

    /** 系统分类列表（界面标注"受保护"）。 */
    public List<Category> systemCategories() {
        return categories.findSystemCategories();
    }

    private String pathOf(List<Category> all, Category category) {
        if (category.parentId() == null) {
            return category.name();
        }
        return all.stream().filter(c -> c.id().equals(category.parentId()))
                .map(parent -> parent.name() + " / " + category.name())
                .findFirst().orElse(category.name());
    }

    private void ensureNotProtected(Category category, String action) {
        if (category.isProtected()) {
            throw new BusinessException(String.format("「%s」是系统分类，不能%s。", category.name(), action),
                    "系统分类承担着「兜底」与「不计入统计」的语义，改动会让已有数据的解释失效。");
        }
    }
}
