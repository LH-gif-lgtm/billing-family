package com.billing.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.db.DbException;
import com.billing.domain.ActiveStatus;
import com.billing.domain.Member;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 成员仓储测试：默认成员的唯一性与原子切换。
 */
class MemberRepositoryTest extends RepositoryTestBase {

    @Test
    @DisplayName("T-Repo-01：新增成员并完整读回")
    void insertAndReadBack() {
        long id = members.insert(new Member(null, "妈妈", ActiveStatus.ACTIVE, false, 2, "管账", null, null));

        Member loaded = members.findById(id).orElseThrow();
        assertEquals("妈妈", loaded.name());
        assertTrue(loaded.isActive());
        assertFalse(loaded.isDefault());
        assertEquals("管账", loaded.remark());
    }

    @Test
    @DisplayName("默认成员只有「我」一个（种子数据）")
    void defaultMemberFromSeed() {
        Member defaultMember = members.findDefault().orElseThrow();

        assertEquals("我", defaultMember.name());
        assertEquals(1, members.findAll().stream().filter(Member::isDefault).count());
    }

    @Test
    @DisplayName("切换默认成员是原子的：旧默认被取消，全库仍然只有一个默认")
    void switchDefaultMovesFlagAtomically() {
        long momId = members.insert(Member.create("妈妈"));

        members.switchDefault(momId);

        assertEquals("妈妈", members.findDefault().orElseThrow().name());
        assertEquals(1, members.findAll().stream().filter(Member::isDefault).count(),
                "切换后必须仍然只有一个默认成员（数据库部分唯一索引兜底）");
        assertFalse(members.findById(meId).orElseThrow().isDefault(), "「我」不再默认");
    }

    @Test
    @DisplayName("切换到不存在的成员：报错且不改变当前默认成员（不能静默清空默认）")
    void switchDefaultOnMissingMemberFails() throws java.sql.SQLException {
        DbException failure = assertThrows(DbException.class, () -> members.switchDefault(999_999L));

        assertTrue(failure.userMessage().contains("找不到"), failure.userMessage());
        assertTrue(failure.userMessage().contains("数据没有被修改"));
        assertTrue(members.findDefault().isPresent(), "默认成员必须仍然存在（这是曾被漏掉的一种静默失故障）");
        assertEquals("我", members.findDefault().orElseThrow().name());
        assertEquals(1, members.findAll().stream().filter(Member::isDefault).count());
        // 该测试不需要基础夹具之外的额外数据；显式引用夹具以便阅读
        assertTrue(meId > 0);
    }

    @Test
    @DisplayName("重复的默认成员被数据库拒绝（唯一索引），提示可读")
    void secondDefaultIsRejected() {
        DbException failure = assertThrows(DbException.class,
                () -> members.insert(new Member(null, "爸爸", ActiveStatus.ACTIVE, true, 3, null, null, null)));

        assertTrue(failure.userMessage().contains("默认"), failure.userMessage());
        assertTrue(failure.userMessage().contains("数据没有被修改"));
    }

    @Test
    @DisplayName("成员重名被拒绝")
    void duplicateNameIsRejected() {
        DbException failure = assertThrows(DbException.class, () -> members.insert(Member.create("我")));

        assertTrue(failure.userMessage().contains("同名"), failure.userMessage());
    }

    @Test
    @DisplayName("列表顺序：启用在前，其次按排序值")
    void findAllOrdersByStatusThenSort() {
        members.insert(new Member(null, "爸爸", ActiveStatus.ACTIVE, false, 0, null, null, null));
        members.insert(new Member(null, "爷爷", ActiveStatus.INACTIVE, false, 0, null, null, null));

        List<Member> all = members.findAll();

        assertEquals(3, all.size());
        assertEquals("爸爸", all.get(0).name(), "启用且排序值最小的排最前");
        assertEquals("我", all.get(1).name(), "「我」的排序值为 1");
        assertEquals("爷爷", all.get(2).name(), "停用的排在最后，尽管排序值最小");
        assertEquals(2, members.findActive().size());
    }

    @Test
    @DisplayName("更新名称、状态与排序生效；默认成员可被停用（是否允许由 Service 判断）")
    void updateEditableFields() {
        Member me = members.findById(meId).orElseThrow();
        members.update(me.withName("本人").withStatus(ActiveStatus.INACTIVE));

        Member loaded = members.findById(meId).orElseThrow();
        assertEquals("本人", loaded.name());
        assertFalse(loaded.isActive());
        assertTrue(loaded.isDefault(), "停用不影响默认标记本身");
    }

    @Test
    @DisplayName("未保存的成员不能被更新")
    void updateUnsavedFails() {
        DbException failure = assertThrows(DbException.class, () -> members.update(Member.create("临时")));
        assertTrue(failure.userMessage().contains("尚未保存"), failure.userMessage());
    }

    @Test
    @DisplayName("名称存在性检查与计数")
    void existenceAndCount() {
        assertTrue(members.existsByName("我"));
        assertFalse(members.existsByName("不存在"));
        assertEquals(1, members.count());

        members.insert(Member.create("妈妈"));
        assertEquals(2, members.count());
    }
}
