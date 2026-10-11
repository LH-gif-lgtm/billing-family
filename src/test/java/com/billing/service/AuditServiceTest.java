package com.billing.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.domain.AuditAction;
import com.billing.domain.AuditLog;
import com.billing.domain.PageResult;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 操作日志服务的语义测试。
 *
 * <p>这里测的不是"能不能写进去"，而是两条事务契约（BR-1010 / BR-1011），它们决定了审计能否作为
 * 事后追溯的依据：
 * <ol>
 *   <li>成功记录与业务写入<b>同生共死</b>：事务回滚时审计也要消失，否则会出现"日志说改了、数据却没改"；</li>
 *   <li>失败记录<b>独立成事务</b>：外层事务回滚后它依然在，否则最需要留痕的失败反而没有记录。</li>
 * </ol>
 */
class AuditServiceTest extends ServiceTestBase {

    @Test
    @DisplayName("BR-1010：业务事务回滚时，同事务内的审计记录一并回滚")
    void successAuditRollsBackWithBusinessTransaction() {
        long before = audit.count();

        assertThrowsIllegalState(() -> transactions.inTransaction(() -> {
            accounts.applyBalanceDelta(cashAccountId, 10_000L);
            audit.success(AuditAction.BALANCE_RECALC, AuditLog.TargetType.ACCOUNT, cashAccountId,
                    Map.of("note", "会随事务一起回滚"));
            throw new IllegalStateException("模拟业务失败");
        }));

        assertEquals(before, audit.count(), "事务回滚后不应留下审计记录");
        assertEquals(0L, accounts.findById(cashAccountId).orElseThrow().balanceMinor().toMinor(),
                "余额也应回到操作前");
    }

    private void assertThrowsIllegalState(Runnable action) {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, action::run);
    }

    @Test
    @DisplayName("BR-1011：失败记录独立成事务，外层回滚后依然保留")
    void failureAuditSurvivesRollback() {
        long before = audit.count();

        assertThrowsIllegalState(() -> transactions.inTransaction(() -> {
            accounts.applyBalanceDelta(cashAccountId, 10_000L);
            throw new IllegalStateException("模拟业务失败");
        }));
        audit.failure(AuditAction.BALANCE_RECALC, AuditLog.TargetType.ACCOUNT, cashAccountId,
                "BILL-2026-000001", "模拟业务失败");

        assertEquals(before + 1, audit.count(), "失败审计必须独立落库");
        AuditLog entry = audit.query(null, null, AuditAction.BALANCE_RECALC, null, null, 1, 10)
                .items().get(0);
        assertEquals(AuditLog.AuditResult.FAILURE, entry.result());
        assertEquals("BILL-2026-000001", entry.errorCode());
        assertEquals("模拟业务失败", entry.message());
    }

    @Test
    @DisplayName("变更前后快照被记录为 JSON，超长时转为合法摘要")
    void auditSnapshotsAreJson() {
        audit.success(AuditAction.ACCOUNT_UPDATE, AuditLog.TargetType.ACCOUNT, cashAccountId,
                Map.of("name", "旧名字"), Map.of("name", "新名字"));

        AuditLog entry = audit.historyOf(AuditLog.TargetType.ACCOUNT, cashAccountId).get(0);

        assertTrue(entry.beforeJson().contains("旧名字"));
        assertTrue(entry.afterJson().contains("新名字"));
        assertTrue(entry.beforeJson().startsWith("{"), "必须是合法 JSON");
        assertEquals(AuditLog.AuditResult.SUCCESS, entry.result());
        assertEquals("local", entry.operator());
    }

    @Test
    @DisplayName("超长快照转为摘要而不是截断成非法 JSON")
    void oversizedSnapshotBecomesValidSummary() {
        String hugeValue = "长".repeat(10_000);
        audit.success(AuditAction.ACCOUNT_UPDATE, AuditLog.TargetType.ACCOUNT, cashAccountId,
                Map.of("remark", hugeValue));

        String json = audit.historyOf(AuditLog.TargetType.ACCOUNT, cashAccountId).get(0).afterJson();

        assertTrue(json.contains("\"truncated\":true"), "应转为摘要：" + json.substring(0, 80));
        assertTrue(json.contains("originalLength"));
        assertTrue(json.startsWith("{") && json.endsWith("}"), "摘要仍必须是合法 JSON");
    }

    @Test
    @DisplayName("按对象查询历史：账单/账户详情页的\"修改轨迹\"")
    void historyByTarget() {
        audit.success(AuditAction.ACCOUNT_CREATE, AuditLog.TargetType.ACCOUNT, cashAccountId,
                Map.of("name", "现金"));
        audit.success(AuditAction.ACCOUNT_UPDATE, AuditLog.TargetType.ACCOUNT, cashAccountId,
                Map.of("name", "现金2"));
        audit.success(AuditAction.CATEGORY_UPDATE, AuditLog.TargetType.CATEGORY, 15L,
                Map.of("name", "买菜"));

        assertEquals(2, audit.historyOf(AuditLog.TargetType.ACCOUNT, cashAccountId).size());
        assertEquals(1, audit.historyOf(AuditLog.TargetType.CATEGORY, 15L).size());
        assertEquals(0, audit.historyOf(AuditLog.TargetType.ACCOUNT, 999_999L).size());
    }

    @Test
    @DisplayName("按时间范围与动作查询；无匹配时返回空页而不是异常")
    void queryByFilters() {
        audit.success(AuditAction.MEMBER_CREATE, AuditLog.TargetType.MEMBER, meId, Map.of("name", "妈妈"));
        audit.success(AuditAction.ACCOUNT_UPDATE, AuditLog.TargetType.ACCOUNT, cashAccountId,
                Map.of("name", "现金"));

        LocalDate today = LocalDate.now();
        PageResult<AuditLog> byAction = audit.query(today, today, AuditAction.MEMBER_CREATE,
                null, null, 1, 10);
        PageResult<AuditLog> byTargetType = audit.query(today, today, null,
                AuditLog.TargetType.ACCOUNT, null, 1, 10);
        PageResult<AuditLog> outOfRange = audit.query(today.minusDays(10), today.minusDays(5), null,
                null, null, 1, 10);
        PageResult<AuditLog> missingTarget = audit.query(null, null, null, null, 999_999L, 1, 10);

        assertEquals(1, byAction.totalCount());
        assertEquals(1, byTargetType.totalCount());
        assertTrue(outOfRange.isEmpty(), "时间范围左闭右开，范围的记录不应混入");
        assertTrue(missingTarget.isEmpty());
        assertFalse(byAction.items().get(0).action().label().isBlank());
    }

    @Test
    @DisplayName("审计动作的中文名称可读（操作日志页直接显示）")
    void actionLabelsAreReadable() {
        assertEquals("新增账户", AuditAction.ACCOUNT_CREATE.label());
        assertEquals("以流水重算余额", AuditAction.BALANCE_RECALC.label());
        assertEquals("切换默认成员", AuditAction.MEMBER_DEFAULT_CHANGE.label());
    }
}
