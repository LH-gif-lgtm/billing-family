package com.billing.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.domain.ColumnMapping;
import com.billing.domain.ImportPreview;
import com.billing.domain.Money;
import com.billing.domain.SourceFormat;
import com.billing.domain.TxnSource;
import com.billing.service.ImportService;
import com.billing.support.TempDb;
import com.billing.ui.viewmodel.ImportExportViewModel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 导入导出的界面视图模型测试（阶段 12）。
 *
 * <p>最要紧的一条是 {@link #suggestsMappingFromHeaderNames()}：向导的第二步靠"按列名猜一次映射"
 * 来省掉用户手工选列，猜错方向的后果是<b>整批收入变成支出</b>。
 * 因此这里用一份真实形态的表头（中文列名 + 银行常见的"收入/支出"两列）来钉住猜测结果。
 */
class ImportExportUiTest {

    @TempDir
    Path temp;

    private AppPaths paths;
    private Database database;
    private AppServices services;
    private ImportExportViewModel viewModel;
    private long cashId;
    private long foodId;

    @BeforeEach
    void setUp() {
        paths = TempDb.paths(temp);
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        services = AppServices.create(database, paths, AppVersion.VERSION);
        long identityId = services.authenticationService().identities().get(0).id();
        services.authenticationService().initializeCredential(identityId, "PIN",
                "482913".toCharArray());
        services.securitySession().switchTo(services.authenticationService()
                .authenticate(identityId, "482913".toCharArray()));
        viewModel = new ImportExportViewModel(services.importService(), services.exportService(),
                services.accountService(), services.categoryService(),
                services.authorizedExportService(), services.privilegedOperations(),
                services.familyFinanceService(), services.securitySession());
        cashId = services.accounts().findByName("现金").orElseThrow().id();
        foodId = services.categoryService().resolveByName("买菜",
                com.billing.domain.CategoryType.EXPENSE).orElseThrow().id();
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    // ================= 映射猜测 =================

    @Test
    @DisplayName("按列名自动猜出列映射（日期 / 金额 / 备注 / 分类 / 收支方向）")
    void suggestsMappingFromHeaderNames() throws Exception {
        viewModel.selectFile(csv("""
                交易日期,交易金额,收支,分类,备注
                2026-09-15,68.00,支,买菜,超市采购
                """), -1);

        ColumnMapping suggested = viewModel.suggestMapping(cashId);

        assertEquals(0, suggested.dateColumn(), "「交易日期」应当被认成日期列");
        assertEquals(1, suggested.amountColumn(), "「交易金额」应当被认成金额列");
        assertEquals(2, suggested.typeColumn(), "「收支」应当被认成方向列");
        assertEquals(3, suggested.categoryColumn());
        assertEquals(4, suggested.remarkColumn());
        assertEquals(ColumnMapping.AmountMode.POSITIVE_MEANS_EXPENSE, suggested.amountMode(),
                "只有一列金额时按记账软件的常见约定：正数为支出");
        assertEquals(cashId, suggested.defaultAccountId());
        assertNotNull(suggested.defaultCategoryId(), "默认分类应当自动选中第一个可选支出分类");
    }

    @Test
    @DisplayName("表头是「收入 / 支出」两列时切换成两列模式")
    void suggestsTwoColumnModeForBankExports() throws Exception {
        viewModel.selectFile(csv("""
                日期,收入,支出,摘要
                2026-09-15,,68.00,买菜
                """), -1);

        ColumnMapping suggested = viewModel.suggestMapping(cashId);

        assertEquals(ColumnMapping.AmountMode.TWO_COLUMNS, suggested.amountMode());
        assertTrue(suggested.incomeColumn() != null && suggested.expenseColumn() != null,
                "两列都要认出来：" + suggested.describe());
        assertEquals(3, suggested.remarkColumn(), "「摘要」应当被认成备注列");
    }

    @Test
    @DisplayName("认不出来的列不猜（宁可让用户选，也不要默默按错误的列导入）")
    void doesNotGuessUnknownColumns() throws Exception {
        viewModel.selectFile(csv("""
                第一列,第二列,第三列
                2026-09-15,68.00,买菜
                """), -1);

        ColumnMapping suggested = viewModel.suggestMapping(cashId);

        assertEquals(null, suggested.dateColumn(), "认不出日期列时不猜");
        assertEquals(null, suggested.remarkColumn());
    }

    // ================= 预览 =================

    @Test
    @DisplayName("预览：有效/警告/错误分类正确，界面行与问题清单都齐备")
    void previewFeedsTheWizardSteps() throws Exception {
        viewModel.selectFile(csv("""
                日期,金额,备注
                2026-09-15,68.00,买菜
                2026-09-16,12.3.4,写错了
                """), -1);
        ColumnMapping mapping = viewModel.suggestMapping(cashId);
        ImportPreview preview = viewModel.refreshPreview(mapping);

        assertEquals(1, preview.validCount());
        assertEquals(1, preview.errorRowCount());
        assertFalse(viewModel.preview().canImport());
        assertTrue(viewModel.previewSummary().contains("错误 1 行"), viewModel.previewSummary());

        List<ImportExportViewModel.PreviewRow> rows = viewModel.previewRows(50);
        assertEquals(1, rows.size(), "预览表里只列可导入的行");
        assertEquals("68.00", plain(rows.get(0).amountText()));
        assertEquals("支出", rows.get(0).typeLabel());

        List<ImportExportViewModel.IssueRow> issues = viewModel.issueRows();
        assertEquals(1, issues.size());
        assertTrue(issues.get(0).error());
        assertEquals("第 3 行", issues.get(0).rowText());
    }

    @Test
    @DisplayName("解析器给出的说明会显示给用户（编码、分隔符、表头行）")
    void parseNotesAreVisible() throws Exception {
        viewModel.selectFile(csv("日期,金额,备注\n2026-09-15,68.00,买菜\n"), -1);

        String notes = viewModel.parseNotesProperty().get();

        assertTrue(notes.contains("编码"), notes);
        assertTrue(notes.contains("分隔符"), notes);
    }

    // ================= 执行与撤销 =================

    @Test
    @DisplayName("向导第三步之后：执行导入、列表刷新、撤销可用")
    void executeThenUndoThroughTheViewModel() throws Exception {
        viewModel.selectFile(csv("""
                日期,金额,备注
                2026-09-15,68.00,买菜
                2026-09-16,12.00,早餐
                """), -1);
        viewModel.refreshPreview(viewModel.suggestMapping(cashId));

        ImportService.ImportResult result = viewModel.execute(
                services.securitySession().requireCurrent(), null);

        assertEquals(2, result.importedRows());
        assertTrue(result.describe().contains("已导入 2 笔"), result.describe());
        assertEquals(1, viewModel.batches().size());
        ImportExportViewModel.BatchRow row = viewModel.batches().get(0);
        assertTrue(row.canRevert(), "刚导入的批次应当可以撤销");
        assertTrue(viewModel.headerTextProperty().get().contains("1 次可以撤销"),
                viewModel.headerTextProperty().get());

        String undoMessage = viewModel.undo(services.securitySession().requireCurrent(),
                row.id(), "导错了");

        assertTrue(undoMessage.contains("已撤销"), undoMessage);
        assertFalse(viewModel.batches().get(0).canRevert(), "撤销之后不能再撤销");
        assertTrue(viewModel.batches().get(0).revertReason().contains("导错了"));
        assertEquals(0, services.txns().count(com.billing.domain.TxnQuery.builder().build()));
        assertEquals(2, services.txns().count(
                com.billing.domain.TxnQuery.builder().includeVoided(true).build()),
                "账单被作废但仍在");
    }

    @Test
    @DisplayName("导入的账单来源是 IMPORT 且带批次号（可在账单列表里分辨）")
    void importedTxnsAreMarked() throws Exception {
        viewModel.selectFile(csv("日期,金额,备注\n2026-09-15,68.00,买菜\n"), -1);
        viewModel.refreshPreview(viewModel.suggestMapping(cashId));
        ImportService.ImportResult result = viewModel.execute(
                services.securitySession().requireCurrent(), null);

        var saved = services.txns().search(com.billing.domain.TxnQuery.builder().build())
                .items().get(0);

        assertEquals(TxnSource.IMPORT, saved.txn().source());
        assertEquals(result.batchId(), saved.txn().importBatchId());
        assertEquals(LocalDate.of(2026, 9, 15), saved.txn().txnTime().toLocalDate());
    }

    // ================= 档案 =================

    @Test
    @DisplayName("保存档案后可套用，列表里能看到")
    void saveProfileAndReuse() throws Exception {
        viewModel.selectFile(csv("日期,金额,备注\n2026-09-15,68.00,买菜\n"), -1);
        ColumnMapping mapping = viewModel.suggestMapping(cashId);

        String message = viewModel.saveProfile("我的导出", mapping);

        assertTrue(message.contains("已保存"), message);
        assertEquals(1, viewModel.profiles().size());
        assertEquals("我的导出", viewModel.profiles().get(0).name());
        assertEquals("CSV / 文本 (.csv)", viewModel.profiles().get(0).formatLabel());
        assertEquals(SourceFormat.CSV,
                SourceFormat.ofFileName(viewModel.profiles().get(0).name() + ".csv"));

        ColumnMapping restored = viewModel.mappingOf(viewModel.profiles().get(0).id());
        assertEquals(mapping.dateColumn(), restored.dateColumn());

        viewModel.deleteProfile(viewModel.profiles().get(0).id());
        assertTrue(viewModel.profiles().isEmpty());
    }

    // ================= 导出 =================

    @Test
    @DisplayName("导出：文件落在导出目录，导出列表能看到")
    void exportAppearsInRecentList() throws Exception {
        // 导出必须走授权查询；夹具也通过统一门面建立 TXN 资源归属。
        services.familyFinanceService().createTransaction(
                services.securitySession().requireCurrent(),
                com.billing.service.TransactionCommand
                        .expense(Money.parse("68"), cashId, foodId,
                                LocalDate.of(2026, 9, 15).atTime(12, 0))
                        .withRemark("买菜").confirmedByUser(),
                com.billing.domain.DataVisibility.PRIVATE);

        String message = viewModel.exportCsv(services.securitySession().requireCurrent(),
                ImportExportViewModel.allQuery(), paths.exportDir());

        assertTrue(message.contains("已导出 1 行"), message);
        List<String> recent = viewModel.recentExports(paths.exportDir());
        assertEquals(1, recent.size());
        assertTrue(recent.get(0).endsWith(".csv"), recent.get(0));
        assertTrue(Files.exists(paths.exportDir().resolve(recent.get(0))));
    }

    @Test
    @DisplayName("没有文件时预览会明确报错，而不是抛一个空指针")
    void previewWithoutFileFailsClearly() {
        RuntimeException failure = assertThrows(RuntimeException.class,
                () -> viewModel.refreshPreview(viewModel.suggestMapping(cashId)));

        assertTrue(failure.getMessage().contains("请先选择"), failure.getMessage());
    }

    // ================= 夹具 =================

    private Path csv(String text) throws Exception {
        Path file = temp.resolve("ui_import_" + System.nanoTime() + ".csv");
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
        return file;
    }

    private static String plain(String amountText) {
        return amountText.replace("¥", "").replace(",", "");
    }
}
