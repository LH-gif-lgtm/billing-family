package com.billing.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.backup.DbSnapshot;
import com.billing.domain.AuditAction;
import com.billing.domain.AuditLog;
import com.billing.domain.DataVisibility;
import com.billing.domain.ImportBatch;
import com.billing.domain.Money;
import com.billing.domain.ParsedTxn;
import com.billing.domain.SecuredResourceType;
import com.billing.domain.SourceFormat;
import com.billing.domain.TxnQuery;
import com.billing.domain.TxnType;
import com.billing.infra.BusinessException;
import com.billing.report.ComparisonMode;
import com.billing.report.ReportComparison;
import com.billing.report.ReportPeriod;
import com.billing.report.ReportRequest;
import com.billing.report.ReportType;
import com.billing.repository.FamilySecurityRepository;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** H1：历史导入授权必须按证据修复，不能默认管理员或当前账户权限。 */
class HistoricalImportRepairServiceTest extends ServiceTestBase {

    @Test
    @DisplayName("H1-01：缺少授权的历史导入只有在批次成功、审计唯一且账户无冲突时可修复")
    void repairsOnlyEvidenceBackedRows() throws Exception {
        long beforeExpense = reportExpenseMinor();
        long batchId = historicalBatch("历史导入.csv",
                List.of(parsed(18, "180.00"), parsed(20, "220.00")), true);

        HistoricalImportRepairService.Diagnosis diagnosis = historicalImportRepairService.diagnose();
        assertEquals(2, diagnosis.totalImportTxns());
        assertEquals(2, diagnosis.missingAccess());
        assertEquals(2, diagnosis.repairable());
        assertEquals(0, diagnosis.ambiguous());
        assertEquals(2, diagnosis.rows().size());
        assertTrue(diagnosis.rows().stream().allMatch(HistoricalImportRepairService.Row::repairable));

        assertThrows(BusinessException.class,
                () -> historicalImportRepairService.repair("wrong"));
        assertTrue(familySecurity.access(SecuredResourceType.TXN,
                diagnosis.rows().getFirst().txnId()).isEmpty());
        assertEquals(beforeExpense, reportExpenseMinor(), "确认词错误不得改变任何统计数字");

        HistoricalImportRepairService.RepairResult result =
                historicalImportRepairService.repair(HistoricalImportRepairService.CONFIRM_WORD);
        assertEquals(2, result.repaired());
        assertEquals(0, result.ambiguousRemaining());
        assertNotNull(result.snapshot());
        assertTrue(Files.isRegularFile(result.snapshot()), "修复前快照必须真实存在");
        assertTrue(DbSnapshot.verify(result.snapshot()).integrityOk(),
                "修复前快照必须通过只读完整性校验，才能作为回滚依据");
        assertEquals(0, result.remaining().missingAccess());

        FamilySecurityRepository.ResourceAccess accountAccess = familySecurity
                .access(SecuredResourceType.ACCOUNT, cashAccountId).orElseThrow();
        DataVisibility expectedVisibility = accountAccess.visibility() == DataVisibility.FAMILY
                ? DataVisibility.FAMILY : DataVisibility.PRIVATE;
        for (HistoricalImportRepairService.Row row : diagnosis.rows()) {
            FamilySecurityRepository.ResourceAccess access = familySecurity
                    .access(SecuredResourceType.TXN, row.txnId()).orElseThrow();
            assertEquals(meId, access.ownerMemberId(), "owner 必须是历史导入操作者，不是当前管理员猜测");
            assertEquals(expectedVisibility, access.visibility());
            assertEquals(accountAccess.householdId(), access.householdId());
        }

        long afterExpense = reportExpenseMinor();
        assertEquals(beforeExpense + 40_000, afterExpense,
                "修复后报表必须看到这两笔历史导入，金额按整数分相加");

        List<com.billing.domain.TxnView> exported = authorizedFinanceQueries.exportTransactions(
                adminActor(), TxnQuery.builder()
                        .accountId(cashAccountId)
                        .dateRange(LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 30))
                        .pageSize(TxnQuery.MAX_PAGE_SIZE).build(), 100);
        assertTrue(exported.stream().anyMatch(view -> view.txn().importBatchId() != null
                && view.txn().importBatchId() == batchId));

        assertEquals(1, audit.query(null, null, AuditAction.IMPORT_REPAIR,
                null, null, 1, 10).totalCount());

        HistoricalImportRepairService.RepairResult again =
                historicalImportRepairService.repair(HistoricalImportRepairService.CONFIRM_WORD);
        assertEquals(0, again.repaired(), "重复执行必须幂等");
        assertNull(again.snapshot(), "没有可修复项时不应再生成快照");
        assertEquals(1, audit.query(null, null, AuditAction.IMPORT_REPAIR,
                null, null, 1, 10).totalCount(), "幂等执行不应重复写修复审计");
    }

    @Test
    @DisplayName("H1-02：没有导入审计的缺失授权只报告、不猜测")
    void refusesWhenAuditIsMissing() {
        historicalBatch("无审计.csv", List.of(parsed(10, "88.00")), false);

        HistoricalImportRepairService.Diagnosis diagnosis = historicalImportRepairService.diagnose();
        assertEquals(1, diagnosis.missingAccess());
        assertEquals(0, diagnosis.repairable());
        assertEquals(1, diagnosis.ambiguous());
        assertTrue(diagnosis.rows().getFirst().reason().contains("审计"));

        HistoricalImportRepairService.RepairResult result =
                historicalImportRepairService.repair(HistoricalImportRepairService.CONFIRM_WORD);
        assertEquals(0, result.repaired());
        assertNull(result.snapshot());
        assertEquals(1, result.ambiguousRemaining());
        assertTrue(familySecurity.access(SecuredResourceType.TXN,
                diagnosis.rows().getFirst().txnId()).isEmpty());
    }

    @Test
    @DisplayName("H1-03：账户非家庭可见且历史操作者不是账户所有者时拒绝用当前权限推断")
    void refusesVisibilityConflict() {
        long otherMember = memberService.create("另一成员", null);
        FamilySecurityRepository.ResourceAccess current = familySecurity
                .access(SecuredResourceType.ACCOUNT, cashAccountId).orElseThrow();
        familySecurity.saveAccess(SecuredResourceType.ACCOUNT, cashAccountId,
                current.householdId(), otherMember, DataVisibility.PRIVATE,
                LocalDateTime.now(TEST_CLOCK));

        historicalBatch("权限冲突.csv", List.of(parsed(12, "66.00")), true);

        HistoricalImportRepairService.Diagnosis diagnosis = historicalImportRepairService.diagnose();
        assertEquals(1, diagnosis.missingAccess());
        assertEquals(0, diagnosis.repairable());
        assertEquals(1, diagnosis.ambiguous());
        assertTrue(diagnosis.rows().getFirst().reason().contains("隐私授权"));
    }

    @Test
    @DisplayName("H1-04：修复写入的事务在异常时必须整体回滚，之后仍可正常修复")
    void rollsBackTransactionThenRepairs() {
        historicalBatch("回滚.csv", List.of(parsed(15, "33.00")), true);
        HistoricalImportRepairService.Diagnosis diagnosis = historicalImportRepairService.diagnose();
        HistoricalImportRepairService.Row row = diagnosis.rows().getFirst();
        FamilySecurityRepository.ResourceAccess accountAccess = familySecurity
                .access(SecuredResourceType.ACCOUNT, cashAccountId).orElseThrow();

        assertThrows(IllegalStateException.class, () -> transactions.inTransaction(() -> {
            familySecurity.saveAccess(SecuredResourceType.TXN, row.txnId(),
                    accountAccess.householdId(), meId, DataVisibility.PRIVATE,
                    LocalDateTime.now(TEST_CLOCK));
            throw new IllegalStateException("test: simulate failure after access insert");
        }));
        assertTrue(familySecurity.access(SecuredResourceType.TXN, row.txnId()).isEmpty(),
                "事务失败必须回滚已插入的 resource_access");

        HistoricalImportRepairService.RepairResult repaired =
                historicalImportRepairService.repair(HistoricalImportRepairService.CONFIRM_WORD);
        assertEquals(1, repaired.repaired());
        assertTrue(familySecurity.access(SecuredResourceType.TXN, row.txnId()).isPresent());
    }

    private long historicalBatch(String fileName, List<ParsedTxn> rows, boolean withAudit) {
        ImportBatch running = ImportBatch.running(fileName, "C:\\history\\" + fileName,
                Integer.toHexString(fileName.hashCode()), SourceFormat.CSV, null, rows.size());
        long batchId = importBatches.insert(running);
        importBatches.update(running.succeeded(rows.size(), 0, "history-pre.db",
                LocalDateTime.now(TEST_CLOCK).minusDays(1)).withId(batchId));
        List<Long> ids = transactionService.importRows(rows, batchId);
        assertEquals(rows.size(), ids.size());
        if (withAudit) {
            audit.success(adminActor(), AuditAction.IMPORT, AuditLog.TargetType.TXN, null,
                    Map.of("file", fileName),
                    Map.of("batchId", batchId, "imported", rows.size(),
                            "dateRange", "2026-09-01 ~ 2026-09-30"));
        }
        return batchId;
    }

    private ParsedTxn parsed(int day, String amount) {
        return new ParsedTxn(day, TxnType.EXPENSE, Money.parse(amount), cashAccountId,
                foodCategoryId, meId, LocalDateTime.of(2026, 9, day, 12, 0), "历史导入");
    }

    private long reportExpenseMinor() {
        var result = reportQueryService.summary(adminActor(), new ReportRequest(
                ReportType.SUMMARY, ReportPeriod.THIS_MONTH, null, ComparisonMode.NONE,
                null, 0));
        assertEquals(ReportComparison.Availability.NOT_REQUESTED,
                result.data().comparison().availability());
        return result.data().totals().expense().toMinor();
    }
}
