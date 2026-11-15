package com.billing.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.db.DbException;
import com.billing.domain.Money;
import com.billing.domain.PageResult;
import com.billing.domain.Txn;
import com.billing.domain.TxnQuery;
import com.billing.domain.TxnSource;
import com.billing.domain.TxnStatus;
import com.billing.domain.TxnType;
import com.billing.domain.TxnView;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 账单仓储测试（TEST_PLAN §4.2 的 T-Repo-01 ~ T-Repo-09）。
 *
 * <p>重点覆盖三类"错了也不会报错、只会给出错误结果"的地方：
 * 筛选条件与参数绑定的对应关系、分页边界、以及六种排序变体之间的一致性。
 */
class TxnRepositoryTest extends RepositoryTestBase {

    private static final LocalDateTime DAY_1 = LocalDateTime.of(2026, 9, 1, 10, 0, 0);
    private static final LocalDateTime DAY_2 = LocalDateTime.of(2026, 9, 2, 10, 0, 0);
    private static final LocalDateTime DAY_3 = LocalDateTime.of(2026, 9, 3, 10, 0, 0);

    // ================= T-Repo-01：往返一致 =================

    @Test
    @DisplayName("T-Repo-01：支出往返一致（含中文备注与可选字段为空）")
    void expenseRoundTrip() {
        long id = insert(Txn.expense(Money.parse("68.5"), cashId, foodId, DAY_1).withRemark("买菜 周末")
                .withMember(meId));

        Txn loaded = txns.findById(id).orElseThrow();
        assertEquals(TxnType.EXPENSE, loaded.txnType());
        assertEquals(6850L, loaded.amountMinor().toMinor());
        assertEquals(cashId, loaded.accountId());
        assertEquals(foodId, loaded.categoryId());
        assertEquals(meId, loaded.memberId());
        assertEquals("买菜 周末", loaded.remark());
        assertEquals(TxnStatus.NORMAL, loaded.status());
        assertEquals(TxnSource.MANUAL, loaded.source());
        assertEquals(DAY_1, loaded.txnTime());
        assertEquals(null, loaded.targetAccountId());
        assertEquals(null, loaded.voidReason());
    }

    @Test
    @DisplayName("T-Repo-01：转账往返一致（两个账户、无分类）")
    void transferRoundTrip() {
        long id = insert(Txn.transfer(Money.parse("500"), bankId, cashId, DAY_1));

        Txn loaded = txns.findById(id).orElseThrow();
        assertEquals(TxnType.TRANSFER, loaded.txnType());
        assertEquals(bankId, loaded.accountId());
        assertEquals(cashId, loaded.targetAccountId());
        assertEquals(null, loaded.categoryId(), "转账没有分类");
    }

    @Test
    @DisplayName("T-Repo-01：列表读模型带出关联名称，分类显示为「父 / 子」")
    void viewCarriesDisplayNames() {
        long id = insert(Txn.expense(Money.parse("68"), cashId, foodId, DAY_1).withMember(meId));

        TxnView view = txns.findViewById(id).orElseThrow();
        assertEquals("现金", view.accountName());
        assertEquals("买菜", view.categoryName());
        assertEquals("餐饮", view.categoryParentName());
        assertEquals("餐饮 / 买菜", view.categoryPath());
        assertEquals("现金", view.accountPath());
        assertEquals("我", view.memberName());
        assertTrue(view.countsInStats());
        assertEquals(-6800L, view.txn().signedAmountMinor(), "支出在统计中为负");
    }

    @Test
    @DisplayName("T-Repo-01：转账在列表中显示为「转出 → 转入」")
    void transferViewShowsBothAccounts() {
        long id = insert(Txn.transfer(Money.parse("500"), bankId, cashId, DAY_1));

        TxnView view = txns.findViewById(id).orElseThrow();
        assertEquals("银行卡 → 现金", view.accountPath());
        assertEquals("", view.categoryPath(), "转账没有分类路径");
        assertFalse(view.countsInStats(), "转账不计入收支统计");
        assertEquals(0L, view.txn().signedAmountMinor());
    }

    // ================= 更新 / 作废 =================

    @Test
    @DisplayName("修改账单：字段全部可更新（updated_at 精度为秒，同一秒内修改不会看到变化）")
    void updateChangesAllEditableFields() {
        long id = insert(Txn.expense(Money.parse("68"), cashId, foodId, DAY_1));
        Txn before = txns.findById(id).orElseThrow();

        boolean updated = txns.update(before.withAmount(Money.parse("86")).withRemark("改过了")
                .withAccounts(bankId, null).withTime(DAY_2));

        assertTrue(updated);
        Txn after = txns.findById(id).orElseThrow();
        assertEquals(8600L, after.amountMinor().toMinor());
        assertEquals(bankId, after.accountId());
        assertEquals("改过了", after.remark());
        assertEquals(DAY_2, after.txnTime());
        assertFalse(after.updatedAt().isBefore(before.updatedAt()), "updated_at 不应倒退");
    }

    @Test
    @DisplayName("修改不存在的账单返回 false（Service 据此报错，而不是静默成功）")
    void updateMissingTxnReturnsFalse() {
        Txn ghost = Txn.expense(Money.parse("68"), cashId, foodId, DAY_1);
        Txn withId = new Txn(999_999L, ghost.txnType(), ghost.amountMinor(), ghost.accountId(),
                ghost.targetAccountId(), ghost.categoryId(), ghost.memberId(), ghost.txnTime(),
                ghost.remark(), ghost.status(), ghost.voidReason(), ghost.voidedAt(),
                ghost.source(), ghost.importBatchId(), ghost.submitToken(), ghost.createdAt(),
                ghost.updatedAt());

        assertFalse(txns.update(withId));
    }

    @Test
    @DisplayName("作废：状态与作废信息一起写入；重复作废返回 false（不静默成功）")
    void markVoidIsIdempotentAware() {
        long id = insert(Txn.expense(Money.parse("68"), cashId, foodId, DAY_1));

        assertTrue(txns.markVoid(id, "记错了", DAY_2));
        Txn voided = txns.findById(id).orElseThrow();
        assertEquals(TxnStatus.VOID, voided.status());
        assertEquals("记错了", voided.voidReason());
        assertEquals(DAY_2, voided.voidedAt());

        assertFalse(txns.markVoid(id, "再作废一次", DAY_3), "已作废的账单不能被再次作废");
        assertTrue(txns.unvoid(id));
        assertEquals(TxnStatus.NORMAL, txns.findById(id).orElseThrow().status());
        assertFalse(txns.unvoid(id), "正常账单不能被撤销作废");
    }

    @Test
    @DisplayName("幂等令牌唯一：重复提交被数据库拒绝，且能按令牌查回已保存的账单")
    void submitTokenPreventsDoubleSubmit() {
        long id = insert(Txn.expense(Money.parse("68"), cashId, foodId, DAY_1).withSubmitToken("token-1"));

        assertTrue(txns.findBySubmitToken("token-1").isPresent());
        assertEquals(id, txns.findBySubmitToken("token-1").orElseThrow().id());

        DbException failure = assertThrows(DbException.class,
                () -> insert(Txn.expense(Money.parse("68"), cashId, foodId, DAY_2).withSubmitToken("token-1")));
        assertTrue(failure.userMessage().contains("已经保存过"), failure.userMessage());
    }

    // ================= T-Repo-02 / 03：排序与分页 =================

    @Test
    @DisplayName("T-Repo-02：同一时间的账单用 id 作次级排序，分页结果稳定")
    void pagingIsStableWithSameTimestamp() {
        for (int i = 0; i < 5; i++) {
            insert(Txn.expense(Money.parse("10"), cashId, foodId, DAY_1).withRemark("第 " + i + " 笔"));
        }
        TxnQuery base = TxnQuery.builder().dateRange(LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 1))
                .pageSize(2).build();

        List<String> firstPass = idsOf(pagesOf(base));
        List<String> secondPass = idsOf(pagesOf(base));

        assertEquals(5, firstPass.size());
        assertEquals(firstPass, secondPass, "两次翻页得到的顺序必须一致");
    }

    @Test
    @DisplayName("T-Repo-03：翻页边界——最后一页不满、超出总页数返回空、总数正确")
    void pagingBoundaries() {
        for (int i = 0; i < 5; i++) {
            insert(Txn.expense(Money.parse("10"), cashId, foodId, DAY_1));
        }
        TxnQuery paged = TxnQuery.builder().dateRange(LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 1))
                .pageSize(2).build();

        PageResult<TxnView> first = txns.search(paged);
        assertEquals(5, first.totalCount());
        assertEquals(2, first.size());
        assertEquals(3, first.totalPages());
        assertFalse(first.hasPrevious());
        assertTrue(first.hasNext());
        assertEquals("第 1-2 笔，共 5 笔", first.rangeDescription());

        PageResult<TxnView> last = txns.search(paged.toBuilder().page(3).build());
        assertEquals(1, last.size(), "最后一页只有 1 条");
        assertFalse(last.hasNext());

        PageResult<TxnView> beyond = txns.search(paged.toBuilder().page(9).build());
        assertEquals(0, beyond.size());
        assertEquals(5, beyond.totalCount(), "超出页数时仍应返回正确的总数供界面修正页码");
    }

    @Test
    @DisplayName("T-Repo-03：无匹配结果时返回空页（totalCount 为 0，不抛异常）")
    void emptyResultIsNotAnError() {
        PageResult<TxnView> result = txns.search(TxnQuery.builder()
                .keyword("绝对不存在的关键字").build());

        assertTrue(result.isEmpty());
        assertEquals(0, result.totalCount());
        assertEquals(0, result.totalPages());
    }

    // ================= T-Repo-04：合计 =================

    @Test
    @DisplayName("T-Repo-04：按类型汇总等于逐笔相加，且与列表总数一致")
    void sumByTypeMatchesManualAddition() {
        insertWithEffects(Txn.expense(Money.parse("68"), cashId, foodId, DAY_1));
        insertWithEffects(Txn.expense(Money.parse("12.30"), cashId, foodId, DAY_2));
        insertWithEffects(Txn.income(Money.parse("5000"), bankId, salaryId, DAY_2));
        insertWithEffects(Txn.transfer(Money.parse("500"), bankId, cashId, DAY_3));

        TxnQuery all = TxnQuery.builder()
                .dateRange(LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 30))
                .includeVoided(false).build();
        List<TxnRepository.AmountByType> totals = txns.sumListedByType(all);

        assertEquals(3, totals.size(), "三种类型各一组（转账也在列表里，但金额不参与收支）");
        assertEquals(8030L, totalOf(totals, TxnType.EXPENSE));
        assertEquals(500_000L, totalOf(totals, TxnType.INCOME));
        assertEquals(50_000L, totalOf(totals, TxnType.TRANSFER), "转账单列展示，不计入收支");
        assertEquals(2L, countOf(totals, TxnType.EXPENSE), "支出 2 笔");
        assertEquals(1L, countOf(totals, TxnType.INCOME));
        assertEquals(1L, countOf(totals, TxnType.TRANSFER));
        assertEquals(4, txns.count(all), "总数与列表口径一致");
    }

    private long countOf(List<TxnRepository.AmountByType> totals, TxnType type) {
        return totals.stream().filter(t -> t.type() == type).mapToLong(TxnRepository.AmountByType::count)
                .findFirst().orElse(-1L);
    }

    private long totalOf(List<TxnRepository.AmountByType> totals, TxnType type) {
        return totals.stream().filter(t -> t.type() == type).mapToLong(t -> t.total().toMinor())
                .findFirst().orElse(-1L);
    }

    // ================= T-Repo-05：分类含子类 =================

    @Test
    @DisplayName("T-Repo-05：按一级分类筛选时包含其子分类的账单（BR-509）")
    void categoryFilterIncludesChildren() {
        long child = categories.insert(com.billing.domain.Category.child("水果",
                com.billing.domain.CategoryType.EXPENSE, foodParentId));
        insert(Txn.expense(Money.parse("20"), cashId, foodId, DAY_1));
        insert(Txn.expense(Money.parse("30"), cashId, child, DAY_1));
        insert(Txn.expense(Money.parse("50"), cashId, childForOtherParent(), DAY_1));

        long byParent = txns.count(TxnQuery.builder().categoryId(foodParentId).build());
        long byChild = txns.count(TxnQuery.builder().categoryId(foodId).build());

        assertEquals(2, byParent, "选一级分类「餐饮」应包含「买菜」与「水果」");
        assertEquals(1, byChild, "选二级分类只统计该分类本身");
    }

    /** 取另一个一级分类下的子分类（用于构造"不属于餐饮"的账单）。 */
    private long childForOtherParent() {
        long transport = categoryId("交通", com.billing.domain.CategoryType.EXPENSE, null);
        return categoryId("公交", com.billing.domain.CategoryType.EXPENSE, transport);
    }

    // ================= T-Repo-06：关键字转义 =================

    @Test
    @DisplayName("BUG-021 回归：按账户筛选只匹配该账户（转账的 NULL 转入账户不得让筛选失效）")
    void accountFilterDoesNotMatchOtherAccounts() {
        insert(Txn.expense(Money.parse("10"), cashId, foodId, DAY_1));
        insert(Txn.income(Money.parse("20"), bankId, salaryId, DAY_1));
        insert(Txn.transfer(Money.parse("30"), bankId, cashId, DAY_1));

        assertEquals(2, txns.count(TxnQuery.builder().accountId(cashId).build()),
                "现金：1 笔支出 + 1 笔转入");
        assertEquals(2, txns.count(TxnQuery.builder().accountId(bankId).build()),
                "银行卡：1 笔收入 + 1 笔转出");
        assertEquals(0, txns.count(TxnQuery.builder().accountId(999_999L).build()),
                "不存在的账户不应匹配任何账单");
        assertEquals(0, txns.count(TxnQuery.builder().categoryId(foodId)
                .amountRange(Money.parse("30"), Money.parse("30")).build()),
                "转账没有分类，不应被分类筛选命中");
    }

    @Test
    @DisplayName("BUG-021 回归：按分类筛选不会匹配到转账（转账的分类与父分类都是 NULL）")
    void categoryFilterNeverMatchesTransfers() {
        insert(Txn.expense(Money.parse("10"), cashId, foodId, DAY_1));
        insert(Txn.transfer(Money.parse("30"), bankId, cashId, DAY_1));

        long byCategory = txns.count(TxnQuery.builder().categoryId(foodParentId).build());
        long byAbsentCategory = txns.count(TxnQuery.builder().categoryId(999_999L).build());

        assertEquals(1, byCategory, "只应命中那笔支出");
        assertEquals(0, byAbsentCategory, "不存在的分类不应匹配任何账单（含转账）");
    }

    @Test
    @DisplayName("T-Repo-06：% 与 _ 被转义，搜索「100%」不会匹配到所有账单")
    void likeWildcardsAreEscaped() {
        insert(Txn.expense(Money.parse("10"), cashId, foodId, DAY_1).withRemark("返现 100% 到账"));
        insert(Txn.expense(Money.parse("10"), cashId, foodId, DAY_1).withRemark("普通备注"));
        insert(Txn.expense(Money.parse("10"), cashId, foodId, DAY_1).withRemark("另一种 100x 记录"));

        long percentMatches = txns.count(TxnQuery.builder().keyword("100%").build());
        long underscoreMatches = txns.count(TxnQuery.builder().keyword("__").build());
        long normalMatches = txns.count(TxnQuery.builder().keyword("普通").build());

        assertEquals(1, percentMatches, "% 必须被当作普通字符");
        assertEquals(0, underscoreMatches, "_ 必须被当作普通字符");
        assertEquals(1, normalMatches);
    }

    @Test
    @DisplayName("T-Repo-06：反斜杠与引号不会破坏查询（参数绑定生效）")
    void quotesAndBackslashesAreSafe() {
        insert(Txn.expense(Money.parse("10"), cashId, foodId, DAY_1).withRemark("路径 C:\\tmp 与 '引号'"));

        long matches = txns.count(TxnQuery.builder().keyword("C:\\tmp").build());

        assertEquals(1, matches);
        assertEquals(0, txns.count(TxnQuery.builder().keyword("'; DROP TABLE txn; --").build()));
        assertEquals(1, txns.count(TxnQuery.builder().build()), "表还在，数据没被破坏");
    }

    // ================= T-Repo-07：时间范围 =================

    @Test
    @DisplayName("T-Repo-07：时间范围左闭右开——结束日当天 23:59:59 仍被包含，次日零点不包含")
    void timeRangeIsLeftClosedRightOpen() {
        insert(Txn.expense(Money.parse("10"), cashId, foodId, LocalDateTime.of(2026, 8, 31, 23, 59, 59)));
        insert(Txn.expense(Money.parse("20"), cashId, foodId, LocalDateTime.of(2026, 9, 1, 0, 0, 0)));
        insert(Txn.expense(Money.parse("30"), cashId, foodId, LocalDateTime.of(2026, 9, 30, 23, 59, 59)));
        insert(Txn.expense(Money.parse("40"), cashId, foodId, LocalDateTime.of(2026, 10, 1, 0, 0, 0)));

        long september = txns.count(TxnQuery.forMonth(LocalDate.of(2026, 9, 15)));

        assertEquals(2, september, "9 月的 1 日零点与 30 日 23:59:59 都要包含，不能多也不能少");
    }

    // ================= T-Repo-08：排序白名单 =================

    @Test
    @DisplayName("T-Repo-08：六种排序组合都可用，且返回相同的行集合（只有顺序不同）")
    void allSortVariantsReturnSameRows() {
        insert(Txn.expense(Money.parse("68"), cashId, foodId, DAY_3));
        insert(Txn.expense(Money.parse("12"), cashId, foodId, DAY_1));
        insert(Txn.income(Money.parse("5000"), bankId, salaryId, DAY_2));

        Set<Long> expectedIds = null;
        for (TxnQuery.SortField field : TxnQuery.SortField.values()) {
            for (boolean descending : new boolean[] {true, false}) {
                List<TxnView> rows = txns.search(TxnQuery.builder()
                        .sort(field, descending).pageSize(50).build()).items();
                Set<Long> ids = rows.stream().map(v -> v.txn().id()).collect(Collectors.toSet());

                assertEquals(3, ids.size(), "排序变体 " + field + (descending ? " 降序" : " 升序") + " 丢失了数据");
                if (expectedIds == null) {
                    expectedIds = ids;
                } else {
                    assertEquals(expectedIds, ids,
                            "排序变体 " + field + (descending ? " 降序" : " 升序") + " 的筛选结果与其他变体不一致");
                }
            }
        }
    }

    @Test
    @DisplayName("T-Repo-08：排序方向真的生效（金额升序与降序的首条不同）")
    void sortDirectionTakesEffect() {
        insert(Txn.expense(Money.parse("68"), cashId, foodId, DAY_3));
        insert(Txn.expense(Money.parse("12"), cashId, foodId, DAY_1));
        insert(Txn.expense(Money.parse("500"), cashId, foodId, DAY_2));

        List<TxnView> descending = txns.search(TxnQuery.builder()
                .sort(TxnQuery.SortField.AMOUNT, true).build()).items();
        List<TxnView> ascending = txns.search(TxnQuery.builder()
                .sort(TxnQuery.SortField.AMOUNT, false).build()).items();

        assertEquals(50_000L, descending.get(0).txn().amountMinor().toMinor());
        assertEquals(1200L, ascending.get(0).txn().amountMinor().toMinor());
        assertEquals(descending.stream().map(v -> v.txn().id()).collect(Collectors.toList()).reversed(),
                ascending.stream().map(v -> v.txn().id()).collect(Collectors.toList()));
    }

    // ================= T-Repo-09：参数化与绑定一致性 =================

    @Test
    @DisplayName("T-Repo-09：筛选占位符个数固定为 15（SQL 与绑定不会错位）")
    void filterParamCountIsFixed() {
        assertEquals(15, TxnRepository.filterParamCount(),
                "SQL 里的筛选占位符必须与 bindFilters 的绑定个数一致");
    }

    @Test
    @DisplayName("T-Repo-09：所有筛选条件组合都能正常执行（不会因参数个数不匹配而报错）")
    void allFilterCombinationsExecute() {
        insert(Txn.expense(Money.parse("68"), cashId, foodId, DAY_1).withMember(meId));
        List<TxnQuery> queries = List.of(
                TxnQuery.all(),
                TxnQuery.builder().keyword("买菜").build(),
                TxnQuery.builder().types(EnumSet.of(TxnType.EXPENSE)).build(),
                TxnQuery.builder().includeVoided(true).build(),
                TxnQuery.voidedOnly(),
                TxnQuery.builder().accountId(cashId).build(),
                TxnQuery.builder().categoryId(foodParentId).build(),
                TxnQuery.builder().memberId(meId).build(),
                TxnQuery.builder().amountRange(Money.parse("1"), Money.parse("100")).build(),
                TxnQuery.forMonth(LocalDate.of(2026, 9, 1)),
                TxnQuery.builder().accountId(cashId).categoryId(foodId).memberId(meId)
                        .keyword("买").types(EnumSet.of(TxnType.EXPENSE))
                        .amountRange(Money.parse("1"), Money.parse("1000"))
                        .dateRange(LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 30))
                        .includeVoided(true).sort(TxnQuery.SortField.AMOUNT, false).build());

        for (TxnQuery query : queries) {
            assertTrue(txns.count(query) >= 0, "查询应能执行：" + query.describe());
            txns.search(query);
            txns.sumListedByType(query);
        }
    }

    @Test
    @DisplayName("T-Repo-09：关键词中的 SQL 元字符与 LIKE 通配符按字面量处理（历史 finding 回归）")
    void sqlMetacharactersInKeywordAreBoundLiterally() {
        insert(Txn.expense(Money.parse("10"), cashId, foodId, DAY_1).withRemark("普通备注 100%"));
        insert(Txn.expense(Money.parse("20"), cashId, foodId, DAY_2).withRemark("另一条备注"));
        long baseline = txns.count(TxnQuery.builder().build());

        // 若载荷被拼接进 SQL，会改变查询语义或触发语法错误；参数绑定后应一律零匹配。
        for (String payload : List.of("' OR 1=1 --", "x' OR '1'='1", "'; DROP TABLE txn; --",
                "\" OR \"\"=\"", "' UNION SELECT 1 --")) {
            PageResult<TxnView> result = txns.search(TxnQuery.builder().keyword(payload).build());
            assertTrue(result.isEmpty(), "注入载荷不应匹配任何行：" + payload);
            assertEquals(0, result.totalCount(), "总数也必须为零：" + payload);
            assertEquals(0, txns.count(TxnQuery.builder().keyword(payload).build()));
        }

        // LIKE 通配符必须被转义：单独的 % / _ 只能匹配字面字符。
        assertEquals(1, txns.search(TxnQuery.builder().keyword("%").build()).totalCount(),
                "关键词 % 只能匹配包含字面百分号的备注");
        assertEquals(0, txns.search(TxnQuery.builder().keyword("_").build()).totalCount(),
                "关键词 _ 只能匹配包含字面下划线的备注");
        assertEquals(1, txns.search(TxnQuery.builder().keyword("100%").build()).totalCount());

        // 数据未被注入载荷破坏。
        assertEquals(baseline, txns.count(TxnQuery.builder().build()));
        assertEquals(2, baseline);
    }

    @Test
    @DisplayName("时间范围与金额范围被列出时，边界值参与筛选（含等于）")
    void rangeBoundariesAreInclusive() {
        insert(Txn.expense(Money.parse("100"), cashId, foodId, DAY_1));
        insert(Txn.expense(Money.parse("50"), cashId, foodId, DAY_2));

        long matched = txns.count(TxnQuery.builder()
                .amountRange(Money.parse("50"), Money.parse("100")).build());

        assertEquals(2, matched, "下限与上限都是包含关系");
    }

    // ================= 重复检测与引用统计 =================

    @Test
    @DisplayName("重复检测候选：同账户同金额且时间在窗口内；不同金额或已作废的不返回")
    void duplicateCandidates() {
        long first = insert(Txn.expense(Money.parse("236"), cashId, foodId, DAY_1));
        insert(Txn.expense(Money.parse("236"), cashId, foodId, DAY_1.plusHours(2)));
        insert(Txn.expense(Money.parse("237"), cashId, foodId, DAY_1));
        insert(Txn.expense(Money.parse("236"), cashId, foodId, DAY_1.plusDays(5)));
        long voided = insert(Txn.expense(Money.parse("236"), cashId, foodId, DAY_1));
        txns.markVoid(voided, "重复", DAY_2);

        List<TxnView> candidates = txns.findSimilar(cashId, Money.parse("236"), DAY_1, 24, 10);

        assertEquals(2, candidates.size(), "窗口内同账户同金额且未作废的两笔");
        assertEquals(first, candidates.get(1).txn().id(), "按时间倒序，较早的一笔在后");
    }

    @Test
    @DisplayName("引用统计：账户（含转入）、分类（含子类）、成员")
    void referenceCounts() {
        insert(Txn.expense(Money.parse("68"), cashId, foodId, DAY_1).withMember(meId));
        insert(Txn.transfer(Money.parse("500"), bankId, cashId, DAY_2));

        assertEquals(2, txns.countByAccount(cashId), "作为付款账户 1 次 + 作为转入账户 1 次");
        assertEquals(1, txns.countByAccount(bankId));
        assertEquals(1, txns.countByCategoryIncludingChildren(foodId));
        assertEquals(1, txns.countByCategoryIncludingChildren(foodParentId), "一级分类包含子分类的账单");
        assertEquals(1, txns.countByMember(meId));
    }

    @Test
    @DisplayName("按导入批次读取与整批作废")
    void importBatchQueries() throws java.sql.SQLException {
        long batchId = com.billing.support.DbFixture.insertImportBatch(database, "微信账单_2026-09.xlsx");
        insert(Txn.expense(Money.parse("10"), cashId, foodId, DAY_1).withSource(TxnSource.IMPORT)
                .withImportBatch(batchId));

        assertEquals(1, txns.findByImportBatch(batchId).size());
        assertEquals(0, txns.markVoidByBatch(999L, "不存在的批次", DAY_2));
        assertEquals(1, txns.markVoidByBatch(batchId, "撤销导入", DAY_2));
        assertEquals(TxnStatus.VOID, txns.findById(txns.findByImportBatch(batchId).get(0).id())
                .orElseThrow().status());
        assertEquals("撤销导入", txns.findById(txns.findByImportBatch(batchId).get(0).id())
                .orElseThrow().voidReason());
    }

    @Test
    @DisplayName("导出取数：与逐页查询结果一致（口径必然相同）")
    void fetchAllMatchesPagedSearch() {
        for (int i = 0; i < 7; i++) {
            insert(Txn.expense(Money.parse("10"), cashId, foodId, DAY_1.plusHours(i)));
        }
        TxnQuery query = TxnQuery.builder().pageSize(2).build();

        List<TxnView> exported = txns.fetchAll(query, 100);
        List<String> paged = idsOf(pagesOf(query));

        assertEquals(7, exported.size());
        assertEquals(paged, idsOf(exported));
    }

    @Test
    @DisplayName("导出上限受保护（避免一次拉取过多数据）")
    void fetchAllRespectsMaxRows() {
        for (int i = 0; i < 5; i++) {
            insert(Txn.expense(Money.parse("10"), cashId, foodId, DAY_1.plusHours(i)));
        }

        assertEquals(3, txns.fetchAll(TxnQuery.builder().build(), 3).size());
        assertEquals(5, txns.fetchAll(TxnQuery.builder().build(), TxnRepository.MAX_EXPORT_ROWS + 100).size());
    }

    /** 逐页拉取全部结果（用于与 fetchAll 对比）。 */
    private List<TxnView> pagesOf(TxnQuery query) {
        List<TxnView> all = new ArrayList<>();
        int page = 1;
        while (true) {
            PageResult<TxnView> result = txns.search(query.toBuilder().page(page).build());
            all.addAll(result.items());
            if (!result.hasNext()) {
                return all;
            }
            page++;
        }
    }

    private List<String> idsOf(List<TxnView> views) {
        return views.stream().map(v -> String.valueOf(v.txn().id())).toList();
    }
}
