package com.billing.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.domain.ActiveStatus;
import com.billing.domain.Category;
import com.billing.domain.CategoryType;
import com.billing.domain.Member;
import com.billing.infra.BusinessException;
import com.billing.infra.ValidationException;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 分类与成员业务测试：层级约束、停用联动、系统分类保护、名称解析、默认成员规则。
 */
class CategoryAndMemberServiceTest extends ServiceTestBase {

    // ================= 分类 =================

    @Test
    @DisplayName("新建二级分类：父级与类型自动校验，写入后可选")
    void createChildCategory() {
        long id = categoryService.create(new CategoryService.CreateCommand(
                "水果", CategoryType.EXPENSE, foodParentId, "🍎"));

        Category created = categoryService.require(id);
        assertEquals(2, created.level());
        assertEquals("🍎", created.icon());
        assertTrue(categoryService.listSelectable(CategoryType.EXPENSE).stream()
                .anyMatch(c -> c.name().equals("水果")));
    }

    @Test
    @DisplayName("分类最多两级：挂在二级分类下被拒绝")
    void threeLevelsRejected() {
        long child = categoryService.create(new CategoryService.CreateCommand(
                "水果", CategoryType.EXPENSE, foodParentId, null));

        BusinessException failure = assertThrows(BusinessException.class,
                () -> categoryService.create(new CategoryService.CreateCommand(
                        "三级", CategoryType.EXPENSE, child, null)));

        assertTrue(failure.userMessage().contains("最多两级"), failure.userMessage());
    }

    @Test
    @DisplayName("子分类类型必须与父分类一致")
    void childTypeMustMatchParent() {
        BusinessException failure = assertThrows(BusinessException.class,
                () -> categoryService.create(new CategoryService.CreateCommand(
                        "错类型", CategoryType.INCOME, foodParentId, null)));

        assertTrue(failure.userMessage().contains("不能在其下新建"), failure.userMessage());
    }

    @Test
    @DisplayName("BR-503：同名且启用 → 拒绝；同名但已停用 → 提示可以直接恢复使用")
    void duplicateNameHandling() {
        BusinessException active = assertThrows(BusinessException.class,
                () -> categoryService.create(new CategoryService.CreateCommand(
                        "买菜", CategoryType.EXPENSE, foodParentId, null)));
        assertFalse(active.suggestions().isEmpty());

        categoryService.deactivate(foodCategoryId);

        BusinessException inactive = assertThrows(BusinessException.class,
                () -> categoryService.create(new CategoryService.CreateCommand(
                        "买菜", CategoryType.EXPENSE, foodParentId, null)));
        assertTrue(inactive.userMessage().contains("停用状态"), inactive.userMessage());
        assertTrue(inactive.suggestions().get(0).contains("恢复"), inactive.suggestions().get(0));
    }

    @Test
    @DisplayName("BR-506：停用一级分类会连同子分类一起停用，并报告影响面")
    void deactivateParentAlsoDeactivatesChildren() {
        int affected = categoryService.deactivate(foodParentId);

        assertEquals(6, affected, "「餐饮」+ 5 个子分类");
        assertEquals(ActiveStatus.INACTIVE, categoryService.require(foodParentId).status());
        assertEquals(ActiveStatus.INACTIVE, categoryService.require(foodCategoryId).status());
        assertFalse(categoryService.listSelectable(CategoryType.EXPENSE).stream()
                .anyMatch(c -> c.name().equals("餐饮")));

        long references = categoryService.referenceCount(foodCategoryId);
        assertEquals(0, references, "还没有账单引用");
    }

    @Test
    @DisplayName("恢复一级分类会连同被停用的子分类一起恢复")
    void activateParentRestoresChildren() {
        categoryService.deactivate(foodParentId);

        int affected = categoryService.activate(foodParentId);

        assertEquals(6, affected);
        assertEquals(ActiveStatus.ACTIVE, categoryService.require(foodCategoryId).status());
    }

    @Test
    @DisplayName("父分类停用时，子分类不能单独恢复（避免出现矛盾状态）")
    void cannotActivateChildWhileParentInactive() {
        categoryService.deactivate(foodParentId);

        BusinessException failure = assertThrows(BusinessException.class,
                () -> categoryService.activate(foodCategoryId));

        assertTrue(failure.userMessage().contains("父分类"), failure.userMessage());
    }

    @Test
    @DisplayName("BR-507：系统分类不能改名，也不能停用")
    void systemCategoriesAreProtected() {
        // 刻意用 systemCategories() 而不是按名称解析：分类树里有两个「其他」（顶级 + 购物下的），
        // 按名称解析会拿到任意一个，用它来断言"系统分类受保护"会得到不稳定的结果。
        List<Category> system = categoryService.systemCategories();
        Category other = system.stream()
                .filter(c -> c.name().equals("其他") && c.type() == CategoryType.EXPENSE)
                .findFirst().orElseThrow();
        Category adjustment = system.stream()
                .filter(c -> c.name().equals("余额调整") && c.type() == CategoryType.EXPENSE)
                .findFirst().orElseThrow();

        BusinessException rename = assertThrows(BusinessException.class,
                () -> categoryService.update(other.id(), "别的名字", 0, null));
        assertTrue(rename.userMessage().contains("系统分类"), rename.userMessage());

        BusinessException deactivate = assertThrows(BusinessException.class,
                () -> categoryService.deactivate(adjustment.id()));
        assertTrue(deactivate.userMessage().contains("系统分类"), deactivate.userMessage());
    }

    @Test
    @DisplayName("按名称解析返回同名分类中的第一个：导入时应优先用「父 / 子」路径写法")
    void resolveByNameMayReturnAnySameNamedCategory() {
        // 「其他」在支出侧有两条：购物 → 其他、以及顶级的系统分类。按名称解析不保证拿到哪一条，
        // 这正是导入流程要优先使用路径写法的原因（已在 CategoryService 中说明）。
        Category resolved = categoryService.resolveByName("其他", CategoryType.EXPENSE).orElseThrow();

        assertTrue(resolved.name().equals("其他"));
        assertTrue(categoryService.resolveByName("购物 / 其他", CategoryType.EXPENSE).isPresent(),
                "路径写法能精确定位");
        assertEquals(2, categoryService.listByType(CategoryType.EXPENSE).stream()
                .filter(c -> c.name().equals("其他")).count(), "支出侧有两个「其他」");
    }

    @Test
    @DisplayName("BR-508：「余额调整」不出现在可选分类里，但仍存在于分类树")
    void hiddenCategoryNotSelectable() {
        assertFalse(categoryService.listSelectable(CategoryType.EXPENSE).stream()
                .anyMatch(c -> c.name().equals("余额调整")));
        assertTrue(categoryService.listByType(CategoryType.EXPENSE).stream()
                .anyMatch(c -> c.name().equals("余额调整")), "分类管理页仍能看到它");
    }

    @Test
    @DisplayName("名称解析：支持分类名与「父 / 子」路径两种写法，找不到返回空")
    void resolveByName() {
        assertTrue(categoryService.resolveByName("买菜", CategoryType.EXPENSE).isPresent());
        assertTrue(categoryService.resolveByName("餐饮 / 买菜", CategoryType.EXPENSE).isPresent());
        assertTrue(categoryService.resolveByName("不存在的分类", CategoryType.EXPENSE).isEmpty());
        assertTrue(categoryService.resolveByName(null, CategoryType.EXPENSE).isEmpty());
        assertEquals("餐饮 / 买菜", categoryService.pathOf(foodCategoryId));
    }

    @Test
    @DisplayName("改名与排序生效；改名成同层级已有名称被拒")
    void updateCategory() {
        categoryService.update(foodCategoryId, "买菜（生鲜）", 2, "🥬");

        Category updated = categoryService.require(foodCategoryId);
        assertEquals("买菜（生鲜）", updated.name());
        assertEquals(2, updated.sortOrder());
        assertEquals("🥬", updated.icon());

        BusinessException failure = assertThrows(BusinessException.class,
                () -> categoryService.update(foodCategoryId, "早餐", 2, null));
        assertTrue(failure.userMessage().contains("早餐"), failure.userMessage());
    }

    @Test
    @DisplayName("分类名称超长被字段校验拦下（与数据库 CHECK 一致）")
    void categoryNameLengthValidated() {
        ValidationException failure = assertThrows(ValidationException.class,
                () -> categoryService.create(new CategoryService.CreateCommand(
                        "名".repeat(31), CategoryType.EXPENSE, null, null)));

        assertEquals("name", failure.fieldErrors().get(0).field());
        assertTrue(failure.fieldErrors().get(0).message().contains("最多 30 个字"));
    }

    @Test
    @DisplayName("两级树排序：子分类紧跟父分类")
    void treeOrdering() {
        List<Category> expense = categoryService.listByType(CategoryType.EXPENSE);

        int parentIndex = indexOf(expense, "餐饮");
        assertTrue(parentIndex >= 0);
        assertEquals(2, expense.get(parentIndex + 1).level(), "紧随其后的是它的二级分类");
        assertEquals(ActiveStatus.ACTIVE, expense.get(parentIndex + 1).status());
    }

    private int indexOf(List<Category> categories, String name) {
        for (int i = 0; i < categories.size(); i++) {
            if (categories.get(i).name().equals(name)) {
                return i;
            }
        }
        return -1;
    }

    // ================= 成员 =================

    @Test
    @DisplayName("新建成员：写入并留痕；重名被拒")
    void createMember() {
        long id = memberService.create("妈妈", "管账");

        assertEquals("妈妈", memberService.require(id).name());
        assertEquals("管账", memberService.require(id).remark());

        BusinessException failure = assertThrows(BusinessException.class,
                () -> memberService.create("妈妈", null));
        assertTrue(failure.userMessage().contains("妈妈"), failure.userMessage());
    }

    @Test
    @DisplayName("BR-605：默认成员不能停用（必须先切换默认成员）")
    void defaultMemberCannotBeDeactivated() {
        BusinessException failure = assertThrows(BusinessException.class,
                () -> memberService.deactivate(meId));

        assertTrue(failure.userMessage().contains("默认成员"), failure.userMessage());
        assertTrue(failure.suggestions().get(0).contains("切换"), failure.suggestions().get(0));
    }

    @Test
    @DisplayName("BR-602：切换默认成员后仍然只有一个默认；切换到停用成员被拒")
    void switchDefaultMember() {
        long momId = memberService.create("妈妈", null);
        memberService.switchDefault(momId);

        assertEquals("妈妈", memberService.defaultMember().orElseThrow().name());
        assertEquals(1, memberService.list().stream().filter(Member::isDefault).count());
        assertTrue(memberService.require(meId).canBeDeactivated(), "「我」不再默认，可以停用");

        BusinessException same = assertThrows(BusinessException.class,
                () -> memberService.switchDefault(momId));
        assertTrue(same.userMessage().contains("已经是默认"), same.userMessage());

        memberService.deactivate(meId);
        BusinessException inactive = assertThrows(BusinessException.class,
                () -> memberService.switchDefault(meId));
        assertTrue(inactive.userMessage().contains("停用状态"), inactive.userMessage());
    }

    @Test
    @DisplayName("BR-602：默认成员可以**切回**更早创建的那个（曾经只能单向切换）")
    void switchDefaultBackToAnEarlierMember() {
        long momId = memberService.create("妈妈", null);

        memberService.switchDefault(momId);
        assertEquals("妈妈", memberService.defaultMember().orElseThrow().name());

        // 关键：切回 id 更小的成员。
        // 原实现用一条 UPDATE + 唯一索引逐行检查，行顺序由 SQLite 决定：
        // 目标成员 id 更小时会先给它置 1，而旧默认还是 1 → 撞唯一约束，
        // 界面报「默认成员只能有一个」。这条路径此前没有任何用例走过（只测了正向切换）。
        memberService.switchDefault(meId);
        assertEquals("我", memberService.defaultMember().orElseThrow().name(),
                "应当能切回「我」——反向切换不能因为行的先后顺序而失败");
        assertEquals(1, memberService.list().stream().filter(Member::isDefault).count(),
                "任何时刻都只能有一个默认成员");

        // 再切回「妈妈」，确认可以来回切换
        memberService.switchDefault(momId);
        assertEquals("妈妈", memberService.defaultMember().orElseThrow().name());
        assertEquals(1, memberService.list().stream().filter(Member::isDefault).count());
    }

    @Test
    @DisplayName("停用成员不影响历史账单；成员可以被重新启用")
    void deactivateAndReactivateMember() {
        long momId = memberService.create("妈妈", null);

        memberService.deactivate(momId);
        assertFalse(memberService.listActive().stream().anyMatch(m -> m.name().equals("妈妈")));
        assertTrue(memberService.list().stream().anyMatch(m -> m.name().equals("妈妈")));

        memberService.activate(momId);
        assertTrue(memberService.listActive().stream().anyMatch(m -> m.name().equals("妈妈")));
    }

    @Test
    @DisplayName("成员引用统计（用于界面提示影响面）")
    void memberReferenceCount() {
        assertEquals(0, memberService.referenceCount(meId));
    }
}
