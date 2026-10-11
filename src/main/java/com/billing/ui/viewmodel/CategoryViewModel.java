package com.billing.ui.viewmodel;

import com.billing.domain.Category;
import com.billing.domain.CategoryType;
import com.billing.service.CategoryService;
import java.util.ArrayList;
import java.util.List;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

/**
 * 分类管理页视图模型（P-11）：两级树 + 停用/恢复 + 影响面提示。
 *
 * <p>树的展平由视图模型完成（一级分类后紧跟其子分类），这样 TreeView/TableView 都能直接绑定，
 * 而"子分类必须紧跟父分类"这条展示规则只写一次、可被测试。
 */
public final class CategoryViewModel {

    /** 树行：层级用于缩进，受保护/隐藏等标记用于界面加锁图标。 */
    public record CategoryRow(long id, String name, String icon, int level, String typeLabel,
                              String statusLabel, boolean active, boolean system, boolean hidden,
                              boolean excludeFromStats, String usageText, String path) {

        public String indent() {
            return level == 2 ? "        " : "";
        }

        public String badges() {
            List<String> badges = new ArrayList<>();
            if (system) {
                badges.add("系统");
            }
            if (hidden) {
                badges.add("不显示");
            }
            if (excludeFromStats) {
                badges.add("不计入统计");
            }
            if (!active) {
                badges.add("已停用");
            }
            return String.join(" · ", badges);
        }
    }

    private final CategoryService categoryService;

    private final ObservableList<CategoryRow> rows = FXCollections.observableArrayList();
    private final ReadOnlyStringWrapper summaryText = new ReadOnlyStringWrapper("");
    private final ReadOnlyStringWrapper selectedUsageText = new ReadOnlyStringWrapper("");

    public CategoryViewModel(CategoryService categoryService) {
        this.categoryService = categoryService;
    }

    public ObservableList<CategoryRow> rows() {
        return rows;
    }

    public ReadOnlyStringProperty summaryTextProperty() {
        return summaryText.getReadOnlyProperty();
    }

    /** 选中分类被多少笔账单使用（停用前的影响面提示，BR-511）。 */
    public ReadOnlyStringProperty selectedUsageTextProperty() {
        return selectedUsageText.getReadOnlyProperty();
    }

    public void reload() {
        List<Category> all = categoryService.listAll();
        List<CategoryRow> flattened = new ArrayList<>();
        for (CategoryType type : CategoryType.values()) {
            flattened.addAll(flatten(all, type));
        }
        rows.setAll(flattened);
        long expenses = all.stream().filter(c -> c.type() == CategoryType.EXPENSE).count();
        long incomes = all.stream().filter(c -> c.type() == CategoryType.INCOME).count();
        summaryText.set(String.format("共 %d 个分类（支出 %d、收入 %d）", all.size(), expenses, incomes));
    }

    private List<CategoryRow> flatten(List<Category> all, CategoryType type) {
        List<CategoryRow> result = new ArrayList<>();
        for (Category root : all.stream()
                .filter(c -> c.type() == type && c.isRoot())
                .sorted((a, b) -> Integer.compare(a.sortOrder(), b.sortOrder()))
                .toList()) {
            result.add(toRow(all, root));
            all.stream()
                    .filter(c -> root.id().equals(c.parentId()))
                    .sorted((a, b) -> Integer.compare(a.sortOrder(), b.sortOrder()))
                    .map(child -> toRow(all, child))
                    .forEach(result::add);
        }
        return result;
    }

    /** 选中某个分类时更新"被 N 笔账单使用"的提示。 */
    public void select(long categoryId) {
        long references = categoryService.referenceCount(categoryId);
        selectedUsageText.set(references == 0
                ? "该分类还没有被任何账单使用。"
                : String.format("该分类（含子分类）已被 %d 笔账单使用；停用后历史统计不受影响。", references));
    }

    /** 新建分类；返回提示文案。 */
    public String create(String name, CategoryType type, Long parentId, String icon) {
        long id = categoryService.create(new CategoryService.CreateCommand(name, type, parentId, icon));
        reload();
        return "已新增分类「" + name.strip() + "」";
    }

    /** 改名与排序；返回提示文案。 */
    /**
     * 改名 / 改图标。
     *
     * <p>{@code sortOrder} 传 {@code null} 表示"保持原样"——改名不该顺手改变排序。
     * （界面上的改名入口原来硬编码传 0，于是每改一次名，这个分类就跳到同级最前，
     * 而界面上没有调整排序的入口，用户改不回来。）
     */
    public String rename(long categoryId, String newName, Integer sortOrder, String icon) {
        int order = sortOrder != null ? sortOrder
                : categoryService.require(categoryId).sortOrder();
        categoryService.update(categoryId, newName, order, icon);
        reload();
        return "已保存分类「" + newName.strip() + "」";
    }

    /** 停用分类（一级分类会连同子分类一起停用）；返回影响面提示。 */
    public String deactivate(long categoryId) {
        Category category = categoryService.require(categoryId);
        long references = categoryService.referenceCount(categoryId);
        int affected = categoryService.deactivate(categoryId);
        reload();
        if (affected > 1) {
            return String.format("已停用「%s」及其 %d 个子分类%s", category.name(), affected - 1,
                    references > 0 ? String.format("；%d 笔历史账单与统计保持不变", references) : "");
        }
        return String.format("已停用「%s」%s", category.name(),
                references > 0 ? String.format("；%d 笔历史账单与统计保持不变", references) : "");
    }

    /** 恢复分类（父分类停用时子分类不能单独恢复，由 Service 拒绝并解释）。 */
    public String activate(long categoryId) {
        Category category = categoryService.require(categoryId);
        int affected = categoryService.activate(categoryId);
        reload();
        return affected > 1
                ? String.format("已恢复「%s」及其 %d 个子分类", category.name(), affected - 1)
                : "已恢复「" + category.name() + "」";
    }

    /** 调整排序值（拖动排序后调用）。 */
    public void moveTo(long categoryId, int sortOrder) {
        categoryService.updateSortOrder(categoryId, sortOrder);
        reload();
    }

    private CategoryRow toRow(List<Category> all, Category category) {
        String path = category.parentId() == null ? category.name()
                : all.stream().filter(c -> c.id().equals(category.parentId()))
                        .map(parent -> parent.name() + " / " + category.name())
                        .findFirst().orElse(category.name());
        return new CategoryRow(category.id(), category.name(),
                category.icon() == null ? "" : category.icon(), category.level(),
                category.type().label(), category.status().label(), category.isActive(),
                category.isSystem(), category.isHidden(), category.excludeFromStats(), "", path);
    }
}
