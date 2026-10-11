package com.billing.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.db.DbException;
import com.billing.domain.ActiveStatus;
import com.billing.domain.Category;
import com.billing.domain.CategoryType;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 分类仓储测试：两级树结构、可选性（隐藏项不出现）、以及"只能停用不能删除"的落实。
 */
class CategoryRepositoryTest extends RepositoryTestBase {

    @Test
    @DisplayName("T-Repo-01：新增二级分类并完整读回")
    void insertChildAndReadBack() {
        long id = categories.insert(Category.child("水果", CategoryType.EXPENSE, foodParentId));

        Category loaded = categories.findById(id).orElseThrow();
        assertEquals("水果", loaded.name());
        assertEquals(CategoryType.EXPENSE, loaded.type());
        assertEquals(foodParentId, loaded.parentId());
        assertEquals(2, loaded.level());
        assertTrue(loaded.isActive());
        assertFalse(loaded.isSystem());
    }

    @Test
    @DisplayName("层级与类型约束由数据库守住，并被翻译成可行动的中文提示")
    void hierarchyConstraintsAreTranslated() {
        long child = categories.insert(Category.child("水果", CategoryType.EXPENSE, foodParentId));

        DbException tooDeep = assertThrows(DbException.class,
                () -> categories.insert(Category.child("三级", CategoryType.EXPENSE, child)));
        assertTrue(tooDeep.userMessage().contains("最多两级"), tooDeep.userMessage());

        DbException wrongType = assertThrows(DbException.class,
                () -> categories.insert(new Category(null, "错类型", CategoryType.INCOME, foodParentId,
                        2, ActiveStatus.ACTIVE, false, false, false, 0, null, null, null)));
        assertTrue(wrongType.userMessage().contains("类型"), wrongType.userMessage());
        assertTrue(wrongType.userMessage().contains("数据没有被修改"));
    }

    @Test
    @DisplayName("同父同类型重名被拒绝，并提示可以恢复使用已停用的分类（BR-503）")
    void duplicateNameSuggestsRestoringInactive() {
        DbException failure = assertThrows(DbException.class,
                () -> categories.insert(Category.child("买菜", CategoryType.EXPENSE, foodParentId)));

        assertTrue(failure.userMessage().contains("同名"), failure.userMessage());
        assertTrue(failure.userMessage().contains("恢复使用"), "提示要给出可行动的出路：" + failure.userMessage());
    }

    @Test
    @DisplayName("「其他」在收支两侧各有一条，与「购物 → 其他」不冲突（唯一索引含父级）")
    void sameNameUnderDifferentParentsIsAllowed() {
        assertEquals(2, categories.findByType(CategoryType.EXPENSE).stream()
                .filter(c -> "其他".equals(c.name())).count(), "顶级「其他」+「购物 → 其他」");

        long shoppingId = categoryId("购物", CategoryType.EXPENSE, null);
        assertTrue(categories.findByNameAndParent("其他", CategoryType.EXPENSE, shoppingId).isPresent());
        assertTrue(categories.findByNameAndParent("其他", CategoryType.EXPENSE, null).isPresent());
    }

    @Test
    @DisplayName("可选分类排除已停用与已隐藏项：「余额调整」不出现在记账选择器（BR-508）")
    void selectableExcludesHiddenAndInactive() {
        List<Category> selectable = categories.findSelectable(CategoryType.EXPENSE);

        assertFalse(selectable.stream().anyMatch(c -> "余额调整".equals(c.name())),
                "隐藏分类不得出现在选择器");
        assertEquals(52, selectable.size(),
                "支出侧共 53 条（11 个一级 + 40 个二级 + 顶级「其他」+ 隐藏的「余额调整」），去掉隐藏项剩 52 条");

        long id = categories.insert(Category.child("临时分类", CategoryType.EXPENSE, foodParentId));
        Category created = categories.findById(id).orElseThrow();
        categories.update(created.withStatus(ActiveStatus.INACTIVE));

        assertFalse(categories.findSelectable(CategoryType.EXPENSE).stream()
                .anyMatch(c -> "临时分类".equals(c.name())), "停用后不可选（G-25）");
        assertTrue(categories.findById(id).isPresent(), "停用不等于删除：记录仍然存在（G-22）");
    }

    @Test
    @DisplayName("系统分类可被识别（用于界面加锁标记与保护判断）")
    void systemCategoriesAreIdentifiable() {
        List<Category> system = categories.findSystemCategories();

        assertEquals(4, system.size());
        assertTrue(system.stream().allMatch(Category::isProtected));
        assertEquals(2, system.stream().filter(c -> c.isHidden()).count(), "两个「余额调整」应隐藏");
        assertEquals(2, system.stream().filter(Category::excludeFromStats).count(),
                "两个「余额调整」都不计入收支统计（INV-5 的承载字段）");
    }

    @Test
    @DisplayName("树的输出顺序：同一父级下的子分类紧跟其父")
    void findAllGroupsChildrenUnderParent() {
        List<Category> expense = categories.findByType(CategoryType.EXPENSE);

        int parentIndex = -1;
        for (int i = 0; i < expense.size(); i++) {
            if ("餐饮".equals(expense.get(i).name())) {
                parentIndex = i;
                break;
            }
        }
        assertTrue(parentIndex >= 0, "应能找到「餐饮」");
        assertEquals("早餐", expense.get(parentIndex + 1).name(), "子分类应紧随父分类之后");
        assertEquals(2, expense.get(parentIndex + 1).level());
    }

    @Test
    @DisplayName("子分类查询与计数（停用一级分类前的影响面提示）")
    void childrenLookupAndCount() {
        List<Category> children = categories.findChildren(foodParentId);

        assertEquals(5, children.size(), "餐饮下应有 5 个二级分类");
        assertEquals(5, categories.countChildren(foodParentId));
        assertEquals(0, categories.countChildren(foodId), "二级分类没有子分类");
    }

    @Test
    @DisplayName("排序值调整生效（拖动排序）")
    void sortOrderUpdateWorks() {
        categories.updateSortOrder(foodId, 99);

        assertEquals(99, categories.findById(foodId).orElseThrow().sortOrder());
    }

    @Test
    @DisplayName("更新名称与状态生效；未保存的分类不能更新")
    void updateEditableFields() {
        Category food = categories.findById(foodId).orElseThrow();
        categories.update(food.withName("买菜（生鲜）").withStatus(ActiveStatus.INACTIVE));

        Category loaded = categories.findById(foodId).orElseThrow();
        assertEquals("买菜（生鲜）", loaded.name());
        assertFalse(loaded.isActive());

        DbException failure = assertThrows(DbException.class,
                () -> categories.update(Category.root("还没保存", CategoryType.EXPENSE)));
        assertTrue(failure.userMessage().contains("尚未保存"), failure.userMessage());
    }

    @Test
    @DisplayName("分类总数与种子一致（66 条）")
    void countMatchesSeed() {
        assertEquals(66, categories.count());
    }

    @Test
    @DisplayName("按名称+父级查找：父级为 null 与具体值分别命中不同记录")
    void findByNameAndParentDistinguishesLevels() {
        assertTrue(categories.findByNameAndParent("买菜", CategoryType.EXPENSE, foodParentId).isPresent());
        assertTrue(categories.findByNameAndParent("买菜", CategoryType.EXPENSE, null).isEmpty(),
                "顶级没有叫「买菜」的分类");
        assertTrue(categories.findByNameAndParent("餐饮", CategoryType.INCOME, null).isEmpty(),
                "类型不匹配时不应命中");
    }
}
