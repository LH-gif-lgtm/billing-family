package com.billing.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.domain.AuditAction;
import com.billing.domain.ColumnMapping;
import com.billing.domain.ImportBatch;
import com.billing.domain.ImportBatchStatus;
import com.billing.domain.ImportPreview;
import com.billing.domain.ImportProfile;
import com.billing.domain.Money;
import com.billing.domain.ParsedTxn;
import com.billing.domain.SourceFormat;
import com.billing.domain.TxnQuery;
import com.billing.domain.TxnSource;
import com.billing.domain.TxnStatus;
import com.billing.domain.TxnType;
import com.billing.domain.TxnView;
import com.billing.infra.BusinessException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 导入导出测试（TEST_PLAN §5.4 的 T-Imp-04 ~ T-Imp-10 与 T-Exp-01~03）。
 *
 * <h2>本类守的三条底线</h2>
 * <ol>
 *   <li><b>单事务零部分写入</b>（BR-903）：中途失败时数据库里一笔都不能有——
 *       "导了一半"是最难收拾的状态，用户既不知道进了多少，也不敢重导；</li>
 *   <li><b>撤销是作废而不是删除</b>（BR-911）：撤销后账单仍在（状态为已作废）、余额回退，
 *       半年后还能查到"这批是当初导进来又撤销的"；</li>
 *   <li><b>撤销幂等</b>（BR-912）：重复撤销必须被拒绝，否则余额会被多退一遍。</li>
 * </ol>
 */
class ImportExportServiceTest extends ServiceTestBase {

    // ================= 预览（BR-902/904/905/907） =================

    @Test
    @DisplayName("T-Imp-04：预览分类统计有效/警告/错误行，错误行禁止导入（BR-907）")
    void previewClassifiesRows() throws Exception {
        Path file = csv("""
                日期,金额,备注
                2026-09-15,68.00,买菜
                2026-09-16,12.00,早餐
                2026-09-17,12.3.4,金额写错了
                """);

        ImportPreview preview = importService.preview(adminActor(), file, expenseMapping());

        assertEquals(3, preview.totalRows());
        assertEquals(2, preview.validCount(), "两行有效");
        assertEquals(1, preview.errorRowCount(), "一行金额格式错误");
        assertEquals(0, preview.warningRowCount());
        assertFalse(preview.canImport(), "有错误行时不允许导入（BR-907）");
        assertTrue(preview.blockedReason().contains("1 行存在问题"), preview.blockedReason());

        // 错误必须定位到行号 + 具体原因，并带出原文（BR-905）
        String message = preview.errors().get(0).describe();
        assertTrue(message.startsWith("第 4 行："), message);
        assertTrue(message.contains("12.3.4"), message);
    }

    @Test
    @DisplayName("T-Imp-04b（G-10）：文件内重复行只警告不阻断")
    void duplicateRowsWithinFileAreWarnings() throws Exception {
        Path file = csv("""
                日期,金额,备注
                2026-09-15,68.00,买菜
                2026-09-15,68.00,买菜
                """);

        ImportPreview preview = importService.preview(adminActor(), file, expenseMapping());

        assertTrue(preview.canImport(), "重复只是警告，不阻断（G-10）");
        assertEquals(2, preview.validCount());
        assertEquals(1, preview.warningRowCount());
        assertTrue(preview.warnings().get(0).message().contains("与第 2 行重复"),
                preview.warnings().get(0).message());
    }

    @Test
    @DisplayName("T-Imp-04c（BR-910）：与库中已有账单很像时给出警告（同 G-09 口径）")
    void warnsWhenSimilarTxnAlreadyExists() throws Exception {
        spend("68", LocalDate.of(2026, 9, 15), "买菜");
        Path file = csv("""
                日期,金额,备注
                2026-09-15,68.00,买菜
                """);

        ImportPreview preview = importService.preview(adminActor(), file, expenseMapping());

        assertTrue(preview.canImport(), "警告不阻断");
        assertEquals(1, preview.warningRowCount());
        assertTrue(preview.warnings().get(0).message().contains("账本里已经有一笔很像的账单"),
                preview.warnings().get(0).message());
    }

    @Test
    @DisplayName("T-Imp-10：预览统计与实际一致；有错误行时 execute 被禁止且不写库")
    void previewCountsMatchRealityAndExecuteIsBlocked() throws Exception {
        Path file = csv("""
                日期,金额,备注
                2026-09-15,68.00,买菜
                2026-09-16,错误,早餐
                2026-09-17,20.00,水果
                """);

        ImportPreview preview = importService.preview(adminActor(), file, expenseMapping());
        assertEquals(2, preview.validCount());
        assertEquals(1, preview.errorRowCount());

        assertThrows(BusinessException.class, () -> importService.execute(adminActor(), preview, null));

        assertEquals(0, txnCount(), "被拒绝的导入不得写入任何数据");
        assertEquals(0, importService.listBatches().size(), "被拒绝的导入连批次都不该产生");
    }

    @Test
    @DisplayName("BR-902：预览不写库——预览可以随便重来")
    void previewNeverWrites() throws Exception {
        Path file = csv("日期,金额,备注\n2026-09-15,68.00,买菜\n");

        importService.preview(adminActor(), file, expenseMapping());
        importService.preview(adminActor(), file, expenseMapping());

        assertEquals(0, txnCount());
        assertEquals(0, importBatches.countByStatus(ImportBatchStatus.SUCCESS));
    }

    // ================= 导入（BR-906/908） =================

    @Test
    @DisplayName("T-Imp-06（BR-908）：导入的账单带 source=IMPORT 与批次号，余额同步更新")
    void importWritesTxnsWithBatch() throws Exception {
        long cashBefore = balanceOf(cashAccountId);
        Path file = csv("""
                日期,金额,备注
                2026-09-15,68.00,买菜
                2026-09-16,12.00,早餐
                """);

        ImportPreview preview = importService.preview(adminActor(), file, expenseMapping());
        ImportService.ImportResult result = importService.execute(adminActor(), preview, null);

        assertEquals(2, result.importedRows());
        assertTrue(result.snapshot().getFileName().toString().contains("IMPORT"),
                "导入前必须自动生成快照（G-32）：" + result.snapshot());
        assertEquals(cashBefore - Money.parse("80").toMinor(), balanceOf(cashAccountId),
                "余额按导入的支出扣减");

        List<TxnView> imported = txns.search(TxnQuery.builder().pageSize(50).build()).items();
        assertEquals(2, imported.size());
        for (TxnView view : imported) {
            assertEquals(TxnSource.IMPORT, view.txn().source());
            assertEquals(result.batchId(), view.txn().importBatchId());
        }

        ImportBatch batch = importService.requireBatch(result.batchId());
        assertEquals(ImportBatchStatus.SUCCESS, batch.status());
        assertEquals(2, batch.importedRows());
        assertEquals(1, audit.query(null, null, AuditAction.IMPORT, null, null, 1, 10).totalCount(),
                "一次导入只写一条审计（不是每笔一条）");
    }

    @Test
    @DisplayName("T-Imp-06b（BR-906）：找不到分类时回退到默认分类并给出警告")
    void unknownCategoryFallsBackWithWarning() throws Exception {
        Path file = csv("""
                日期,金额,分类,备注
                2026-09-15,68.00,不存在的分类,买菜
                """);
        ColumnMapping mapping = new ColumnMapping(0, 0, 1, null, null,
                ColumnMapping.AmountMode.POSITIVE_MEANS_EXPENSE, null, null, 2, null, 3, null,
                cashAccountId, foodCategoryId, null);

        ImportPreview preview = importService.preview(adminActor(), file, mapping);

        assertTrue(preview.canImport(), "警告不阻断导入");
        assertEquals(1, preview.warningRowCount());
        // 文案改成"找不到可用分类"：这个名字既可能不存在、也可能已停用，
        // 而停用的分类同样不能用于新记账（G-25）。行为没变（仍是警告 + 用默认分类）。
        assertTrue(preview.warnings().get(0).message().contains("找不到可用分类"),
                preview.warnings().get(0).message());

        ImportService.ImportResult result = importService.execute(adminActor(), preview, null);
        assertEquals(1, result.warningRows());
        TxnView imported = txns.search(TxnQuery.builder().pageSize(10).build()).items().get(0);
        assertEquals(foodCategoryId, imported.txn().categoryId(), "回退到映射里指定的默认分类");
    }

    @Test
    @DisplayName("两列金额模式：收入列与支出列分开（银行流水常见形态）")
    void twoColumnAmountMode() throws Exception {
        Path file = csv("""
                日期,收入,支出,备注
                2026-09-15,,68.00,买菜
                2026-09-16,5000.00,,工资
                """);
        ColumnMapping mapping = new ColumnMapping(0, 0, null, 1, 2,
                ColumnMapping.AmountMode.TWO_COLUMNS, null, null, null, null, 3, null,
                cashAccountId, foodCategoryId, null);

        ImportPreview preview = importService.preview(adminActor(), file, mapping);

        assertTrue(preview.canImport(), preview.blockedReason());
        assertEquals(TxnType.EXPENSE, preview.importableRows().get(0).type());
        assertEquals(TxnType.INCOME, preview.importableRows().get(1).type());
        assertEquals(Money.parse("5000"), preview.importableRows().get(1).amount());
    }

    @Test
    @DisplayName("方向列优先于正负号约定（银行流水的「借 / 贷」列）")
    void typeColumnWinsOverSignConvention() throws Exception {
        Path file = csv("""
                日期,金额,收支,备注
                2026-09-15,68.00,支,买菜
                2026-09-16,5000.00,收,退款
                """);
        ColumnMapping mapping = new ColumnMapping(0, 0, 1, null, null,
                ColumnMapping.AmountMode.POSITIVE_MEANS_INCOME, 2, null, null, null, 3, null,
                cashAccountId, foodCategoryId, null);

        ImportPreview preview = importService.preview(adminActor(), file, mapping);

        assertEquals(TxnType.EXPENSE, preview.importableRows().get(0).type(), "「支」= 支出");
        assertEquals(TxnType.INCOME, preview.importableRows().get(1).type(), "「收」= 收入");
    }

    // ================= 单事务（BR-903 / G-30） =================

    @Test
    @DisplayName("T-Imp-05（G-30）：第 300 行失败时零新增，批次记为失败（账户不存在）")
    void failedImportWritesNothing() throws Exception {
        ImportPreview preview = importService.preview(adminActor(), bigFile(400), expenseMapping());
        assertTrue(preview.canImport(), "先确认这份文件本身是好的");

        // 把第 300 行的账户改成一个不存在的 id：数据库外键会在事务中途拦下它
        ImportPreview tampered = tamper(preview, 299, row -> new ParsedTxn(row.sourceRowNumber(),
                row.type(), row.amount(), 999_999L, row.categoryId(), row.memberId(), row.txnTime(),
                row.remark()));

        assertThrows(RuntimeException.class, () -> importService.execute(adminActor(), tampered, null));

        assertEquals(0, txnCount(), "失败的导入必须零写入（BR-903 / G-30）");
        List<ImportBatch> batches = importService.listBatches();
        assertEquals(1, batches.size(), "失败也要留痕");
        assertEquals(ImportBatchStatus.FAILED, batches.get(0).status());
        assertTrue(batches.get(0).message().contains("已全部回滚"), batches.get(0).message());
        // 失败要留痕（一条 FAILURE 审计），但绝不能留下成功审计
        List<com.billing.domain.AuditLog> importLogs = audit.query(null, null, AuditAction.IMPORT,
                null, null, 1, 10).items();
        assertFalse(importLogs.stream().anyMatch(log ->
                        log.result() == com.billing.domain.AuditLog.AuditResult.SUCCESS),
                "整体失败时不留成功审计：" + importLogs);
    }

    @Test
    @DisplayName("T-Imp-05b（G-30）：第 300 行金额超上限时，前面 299 行也必须回滚")
    void realFailureAtRow300() throws Exception {
        ImportPreview preview = importService.preview(adminActor(), bigFile(320), expenseMapping());
        assertEquals(320, preview.validCount());

        ImportPreview tampered = tamper(preview, 299, row -> new ParsedTxn(row.sourceRowNumber(),
                row.type(), Money.ofMinor(Money.MAX_BALANCE_MINOR), row.accountId(),
                row.categoryId(), row.memberId(), row.txnTime(), row.remark()));

        assertThrows(RuntimeException.class, () -> importService.execute(adminActor(), tampered, null));

        assertEquals(0, txnCount(), "即使前面 299 行都合法，也必须整体回滚");
        assertEquals(0, balanceOf(cashAccountId), "余额也不能留下任何痕迹");
    }

    // ================= 撤销（BR-911 / BR-912） =================

    @Test
    @DisplayName("T-Imp-07（BR-911）：撤销批次把账单全部作废、余额回退、批次状态 REVERTED")
    void revertBatchVoidsTxnsAndRestoresBalance() throws Exception {
        long cashBefore = balanceOf(cashAccountId);
        Path file = csv("""
                日期,金额,备注
                2026-09-15,68.00,买菜
                2026-09-16,12.00,早餐
                """);
        ImportService.ImportResult imported = importService.execute(adminActor(),
                importService.preview(adminActor(), file, expenseMapping()), null);

        ImportService.RevertResult reverted = importService.undoBatch(adminActor(), imported.batchId(), "导错了文件");

        assertEquals(2, reverted.voided());
        assertEquals(cashBefore, balanceOf(cashAccountId), "余额必须回到导入前");
        assertEquals(0, importBatches.countNormalTxns(imported.batchId()), "该批次不应有未作废的账单");
        assertEquals(2, importBatches.countTxns(imported.batchId()), "账单被作废但仍在（不物理删除）");

        ImportBatch batch = importService.requireBatch(imported.batchId());
        assertEquals(ImportBatchStatus.REVERTED, batch.status());
        assertEquals("导错了文件", batch.revertReason());
        for (TxnView view : txns.search(TxnQuery.builder().includeVoided(true).pageSize(10).build())
                .items()) {
            assertEquals(TxnStatus.VOID, view.txn().status());
            assertTrue(view.txn().voidReason().contains("撤销导入"), view.txn().voidReason());
        }
    }

    @Test
    @DisplayName("T-Imp-08（BR-912）：重复撤销被拒绝，余额不会被多退一遍")
    void revertIsIdempotent() throws Exception {
        Path file = csv("日期,金额,备注\n2026-09-15,68.00,买菜\n");
        ImportService.ImportResult imported = importService.execute(adminActor(),
                importService.preview(adminActor(), file, expenseMapping()), null);
        importService.undoBatch(adminActor(), imported.batchId(), "第一次撤销");
        long afterFirstRevert = balanceOf(cashAccountId);

        BusinessException twice = assertThrows(BusinessException.class,
                () -> importService.undoBatch(adminActor(), imported.batchId(), "再撤销一次"));

        assertTrue(twice.getMessage().contains("已经撤销过"), twice.getMessage());
        assertEquals(afterFirstRevert, balanceOf(cashAccountId), "余额不得被重复回退");
    }

    // ================= 导入档案（BR-913） =================

    @Test
    @DisplayName("T-Imp-09（BR-913）：列映射存为档案后可复用；同名保存是更新")
    void profileSavesAndReusesMapping() throws Exception {
        ColumnMapping mapping = expenseMapping();
        long profileId = importService.saveProfile("我的记账导出", SourceFormat.CSV, mapping);

        List<ImportProfile> profiles = importService.listProfiles();
        assertEquals(1, profiles.size());
        assertEquals("我的记账导出", profiles.get(0).name());
        assertEquals(SourceFormat.CSV, profiles.get(0).sourceFormat());

        ColumnMapping restored = importService.mappingOf(profiles.get(0));
        assertEquals(mapping.dateColumn(), restored.dateColumn());
        assertEquals(mapping.amountColumn(), restored.amountColumn());
        assertEquals(mapping.amountMode(), restored.amountMode());
        assertEquals(mapping.defaultAccountId(), restored.defaultAccountId());

        // 用档案里的映射直接导入，并记录档案号
        Path file = csv("日期,金额,备注\n2026-09-15,68.00,买菜\n");
        ImportService.ImportResult result = importService.execute(adminActor(),
                importService.preview(adminActor(), file, restored), profileId);
        assertEquals(profileId, importService.requireBatch(result.batchId()).profileId());

        // 同名保存 = 更新而不是报重名（用户改一个默认账户不该被迫换个名字）
        long again = importService.saveProfile("我的记账导出", SourceFormat.CSV,
                restored.withDefaults(bankAccountId, null, null));
        assertEquals(profileId, again);
        assertEquals(1, importProfiles.count());
        assertEquals(bankAccountId,
                importService.mappingOf(importService.listProfiles().get(0)).defaultAccountId());

        importService.deleteProfile(profileId);
        assertEquals(0, importProfiles.count());
    }

    // ================= 导出（BR-916 ~ BR-919） =================

    @Test
    @DisplayName("T-Exp-01（BR-916）：导出的 CSV 以 UTF-8 BOM 开头，中文完整")
    void csvStartsWithUtf8Bom() throws Exception {
        seedThreeTxns();
        Path dir = temp.resolve("export");

        ExportService.ExportResult result = exportService.exportCsv(
                TxnQuery.builder().pageSize(50).build(), dir);

        byte[] bytes = Files.readAllBytes(result.file());
        assertEquals(3, result.rows());
        assertEquals((byte) 0xEF, bytes[0]);
        assertEquals((byte) 0xBB, bytes[1]);
        assertEquals((byte) 0xBF, bytes[2]);
        String text = new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
        assertTrue(text.startsWith("日期时间,类型,金额"),
                text.substring(0, Math.min(40, text.length())));
        assertTrue(text.contains("买菜"), "中文内容必须完整");
    }

    @Test
    @DisplayName("T-Exp-02（BR-917）：同名文件不覆盖，自动加序号")
    void exportNeverOverwrites() throws Exception {
        seedThreeTxns();
        Path dir = temp.resolve("export");

        Path first = exportService.exportCsv(TxnQuery.builder().pageSize(50).build(), dir).file();
        Path second = exportService.exportCsv(TxnQuery.builder().pageSize(50).build(), dir).file();
        Path third = exportService.exportXlsx(TxnQuery.builder().pageSize(50).build(), dir).file();

        assertNotEquals(first, second);
        assertTrue(Files.exists(first) && Files.exists(second), "两个文件都要在");
        assertTrue(second.getFileName().toString().contains("_2"), second.getFileName().toString());
        assertTrue(third.getFileName().toString().endsWith(".xlsx"), third.getFileName().toString());
    }

    @Test
    @DisplayName("T-Exp-02b（BR-918）：导出是只读操作")
    void exportDoesNotTouchData() throws Exception {
        seedThreeTxns();
        long cashBefore = balanceOf(cashAccountId);
        long auditBefore = audit.count();

        exportService.exportCsv(TxnQuery.builder().pageSize(50).build(), temp.resolve("export"));
        exportService.exportXlsx(TxnQuery.builder().pageSize(50).build(), temp.resolve("export"));

        assertEquals(3, txnCount(), "导出不得增删账单");
        assertEquals(cashBefore, balanceOf(cashAccountId));
        assertEquals(auditBefore, audit.count(), "导出不写审计（它没有改变任何东西）");
    }

    @Test
    @DisplayName("T-Exp-03（BR-919）：xlsx 用流式写法，内容可被重新读出")
    void xlsxExportProducesReadableFile() throws Exception {
        seedThreeTxns();
        Path dir = temp.resolve("export");

        ExportService.ExportResult result = exportService.exportXlsx(
                TxnQuery.builder().pageSize(50).build(), dir);

        assertEquals(3, result.rows());
        try (var workbook = org.apache.poi.ss.usermodel.WorkbookFactory
                .create(result.file().toFile())) {
            var sheet = workbook.getSheetAt(0);
            assertEquals("日期时间", sheet.getRow(0).getCell(0).getStringCellValue());
            assertEquals(3, sheet.getLastRowNum(), "表头 + 3 行（行号从 0 开始）");
            boolean found = false;
            for (int index = 1; index <= 3; index++) {
                if ("买菜".equals(sheet.getRow(index).getCell(7).getStringCellValue())) {
                    found = true;
                }
            }
            assertTrue(found, "导出的内容里应当包含备注「买菜」");
        }
    }

    @Test
    @DisplayName("导出字段正确转义（含逗号、引号、换行、前后空格的备注）")
    void csvEscapesSpecialCharacters() {
        assertEquals("\"买菜,含水果\"", ExportService.csvField("买菜,含水果"));
        assertEquals("\"他说\"\"好\"\"\"", ExportService.csvField("他说\"好\""));
        assertEquals("\"第一行\n第二行\"", ExportService.csvField("第一行\n第二行"));
        assertEquals("\" 前后有空格 \"", ExportService.csvField(" 前后有空格 "));
        assertEquals("普通备注", ExportService.csvField("普通备注"));
    }

    @Test
    @DisplayName("按月份导出（报表页「导出本月」用）")
    void monthQueryExportsOnlyThatMonth() throws Exception {
        spend("68", LocalDate.of(2026, 9, 15), "九月的账");
        spend("99", LocalDate.of(2026, 10, 2), "十月的账");
        Path dir = temp.resolve("export");

        ExportService.ExportResult result = exportService.exportCsv(
                ExportService.monthQuery(LocalDate.of(2026, 9, 1), null, true), dir);

        assertEquals(1, result.rows());
        String text = new String(Files.readAllBytes(result.file()), StandardCharsets.UTF_8);
        assertTrue(text.contains("九月的账"));
        assertFalse(text.contains("十月的账"), "10 月的账单不该出现在 9 月的导出里");
    }

    // ================= 夹具 =================

    /** 支出映射：日期=第 1 列，金额=第 2 列（正数为支出），备注=第 3 列。 */
    private ColumnMapping expenseMapping() {
        return new ColumnMapping(0, 0, 1, null, null,
                ColumnMapping.AmountMode.POSITIVE_MEANS_EXPENSE, null, null, null, null, 2, null,
                cashAccountId, foodCategoryId, null);
    }

    /** 造一个 N 行都合法的文件（用于"第 300 行失败"的用例）。 */
    private Path bigFile(int rows) throws Exception {
        StringBuilder text = new StringBuilder("日期,金额,备注\n");
        for (int index = 1; index <= rows; index++) {
            text.append(String.format("2026-09-%02d,10.00,第 %d 行%n", 1 + (index % 28), index));
        }
        return csv(text.toString());
    }

    /** 把预览里的某一行替换成"有问题的行"，模拟"写到这一行才失败"。 */
    private ImportPreview tamper(ImportPreview preview, int index,
                                 java.util.function.UnaryOperator<ParsedTxn> operator) {
        List<ParsedTxn> rows = new ArrayList<>(preview.importableRows());
        rows.set(index, operator.apply(rows.get(index)));
        return new ImportPreview(preview.fileName(), preview.filePath(), preview.fileSha256(),
                preview.sourceFormat(), preview.totalRows(), rows, preview.issues(),
                preview.headers());
    }

    private Path csv(String text) throws Exception {
        Path file = temp.resolve("import_" + System.nanoTime() + ".csv");
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
        return file;
    }

    private void seedThreeTxns() {
        spend("68", LocalDate.of(2026, 9, 15), "买菜");
        spend("12", LocalDate.of(2026, 9, 16), "买菜");
        income("100", LocalDate.of(2026, 9, 17));
    }

    private void spend(String amount, LocalDate day, String remark) {
        transactionService.create(adminActor(), TransactionCommand
                .expense(Money.parse(amount), cashAccountId, foodCategoryId, day.atTime(12, 0))
                .withRemark(remark).confirmedByUser());
    }

    private void income(String amount, LocalDate day) {
        transactionService.create(adminActor(), TransactionCommand
                .income(Money.parse(amount), bankAccountId, salaryCategoryId, day.atTime(12, 0))
                .confirmedByUser());
    }

    private long txnCount() {
        return txns.count(TxnQuery.builder().includeVoided(true).build());
    }

    private long balanceOf(long accountId) {
        return accounts.findById(accountId).orElseThrow().balanceMinor().toMinor();
    }

    // ================= 导入不得绕过停用规则（V3 复查补） =================

    @Test
    @DisplayName("T-Imp-06c（G-25）：CSV 里写了停用账户的名字，不会被写进那个账户")
    void importCannotWriteIntoDeactivatedAccountByName() throws Exception {
        long bankId = accounts.insert(com.billing.domain.Account.create("待停用卡",
                com.billing.domain.AccountType.BANK_CARD, Money.parse("500")));
        long cardBalanceBefore = balanceOf(bankId);
        accountService.deactivate(adminActor(), bankId);
        String deactivatedName = accountService.require(bankId).name();

        // 这一行的账户名就是那个已停用的账户
        Path file2 = csv("""
                日期,金额,分类,账户,备注
                2026-09-15,68.00,买菜,""" + deactivatedName + """
                ,"停用账户测试"
                """);
        ColumnMapping mapping = new ColumnMapping(0, 0, 1, null, null,
                ColumnMapping.AmountMode.POSITIVE_MEANS_EXPENSE, null, 3, 2, null, 4, null,
                cashAccountId, foodCategoryId, null);

        ImportPreview preview = importService.preview(adminActor(), file2, mapping);

        assertTrue(preview.canImport(), "名字解析不到时回退到默认账户，属于警告而不是阻断");
        assertTrue(preview.warnings().stream()
                        .anyMatch(issue -> issue.message().contains("找不到可用账户")),
                "应当明确告诉用户这个名字不可用（不存在或已停用）："
                        + preview.warnings().stream().map(issue -> issue.message()).toList());

        ImportService.ImportResult result = importService.execute(adminActor(), preview, null);
        assertEquals(0, txns.count(TxnQuery.builder().accountId(bankId).includeVoided(true).build()),
                "停用的账户里一笔账单都不该有");
        assertTrue(result.importedRows() >= 1, "账单应当落到默认账户（现金）上");
        assertEquals(cardBalanceBefore, balanceOf(bankId),
                "停用账户的余额不得被导入改动（它的初始余额是 500 元）");
    }

    @Test
    @DisplayName("T-Imp-06d（G-25）：映射里的默认账户在保存后被停用 → 整批拒绝，不写半笔")
    void importRefusesWhenMappingDefaultAccountWasDeactivated() throws Exception {
        Path file = csv("""
                日期,金额,分类
                2026-09-15,68.00,买菜
                """);
        long cardId = familyFinanceService.createAccount(adminActor(),
                new AccountService.CreateCommand("映射默认卡",
                        com.billing.domain.AccountType.BANK_CARD, Money.parse("500"), null),
                com.billing.domain.DataVisibility.PRIVATE);
        ColumnMapping mapping = new ColumnMapping(0, 0, 1, null, null,
                ColumnMapping.AmountMode.POSITIVE_MEANS_EXPENSE, null, null, 2, null, null, null,
                cardId, foodCategoryId, null);

        // 映射建好之后这个账户被停用
        familyFinanceService.setAccountActive(adminActor(), cardId, false);

        ImportPreview preview = importService.preview(adminActor(), file, mapping);

        assertFalse(preview.canImport(), "默认账户已停用 → 这一行不能导入");
        assertTrue(preview.errors().stream().anyMatch(issue -> issue.message().contains("已停用")),
                "错误信息要说清是哪个账户停用了："
                        + preview.errors().stream().map(issue -> issue.message()).toList());
    }

    @Test
    @DisplayName("T-Imp-06e（G-25）：导入写入前必须过业务校验——写入路径不再绕过 validate")
    void importRowsAreValidatedEvenIfParsingWasBypassed() throws Exception {
        // 直接构造一行"用收入分类记支出"的解析结果（模拟解析层没拦住的情况），
        // 写入必须被拒绝：数据库的 CHECK 只是兜底，业务规则要在 Service 层生效。
        long wrongCategory = categoryService.resolveByName("工资",
                com.billing.domain.CategoryType.INCOME).orElseThrow().id();
        com.billing.domain.ParsedTxn bad = new com.billing.domain.ParsedTxn(1,
                com.billing.domain.TxnType.EXPENSE, Money.parse("68"), cashAccountId,
                wrongCategory, null, LocalDateTime.of(2026, 9, 15, 12, 0), "收入分类记支出");

        com.billing.infra.ValidationException refused = assertThrows(
                com.billing.infra.ValidationException.class,
                () -> transactionService.importRows(List.of(bad), 1L));

        assertTrue(refused.userMessage().contains("第 1 行"), refused.userMessage());
        assertEquals(0, txns.count(TxnQuery.all()), "整批被拒时不得留下任何账单");
    }
}
