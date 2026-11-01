package com.billing.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.domain.DataVisibility;
import com.billing.domain.Money;
import com.billing.report.ComparisonMode;
import com.billing.report.ReportPackage;
import com.billing.report.ReportPeriod;
import com.billing.report.ReportRequest;
import com.billing.report.ReportType;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ReportExportServiceTest extends ServiceTestBase {

    @Test
    @DisplayName("P5-4：报表 CSV 带 BOM、XLSX 多 Sheet，且不覆盖已有文件")
    void exportsReportPackageToCsvAndXlsx() throws Exception {
        LocalDate today = LocalDate.now(TEST_CLOCK);
        familyFinanceService.createTransaction(adminActor(), TransactionCommand
                .income(Money.parse("1000"), cashAccountId, salaryCategoryId,
                        today.withDayOfMonth(5).atTime(9, 0)).confirmedByUser(),
                DataVisibility.PRIVATE);
        familyFinanceService.createTransaction(adminActor(), TransactionCommand
                .expense(Money.parse("200"), cashAccountId, foodCategoryId,
                        today.withDayOfMonth(6).atTime(12, 0)).confirmedByUser(),
                DataVisibility.PRIVATE);
        ReportPackage report = new com.billing.ui.viewmodel.ReportCenterViewModel(
                reportQueryService).load(adminActor(), ReportPeriod.THIS_MONTH, null,
                ComparisonMode.PREVIOUS_PERIOD, 10);
        Path dir = temp.resolve("report-export");

        ReportExportService exporter = new ReportExportService();
        ReportExportService.ExportResult csv = exporter.exportCsv(report, dir);
        var detail = reportQueryService.details(adminActor(), new ReportRequest(
                ReportType.DETAIL, ReportPeriod.CUSTOM, report.summary().metadata().range(),
                ComparisonMode.NONE, null, 0));
        assertTrue(detail.isReady());
        ReportExportService.ExportResult xlsx = exporter.exportXlsx(report, detail.data(), dir);

        assertTrue(Files.size(csv.file()) > 0);
        String text = Files.readString(csv.file(), StandardCharsets.UTF_8);
        assertTrue(text.startsWith("\uFEFF"), "CSV 必须带 UTF-8 BOM");
        assertTrue(text.contains("专业财务报表"));
        assertTrue(text.contains("收入"));
        assertTrue(text.contains("分类"));
        assertTrue(text.contains("账户资金流"));
        assertFalse(text.contains("VOID"), "作废账单不应出现在报表导出中");

        try (var workbook = WorkbookFactory.create(xlsx.file().toFile())) {
            assertTrue(workbook.getNumberOfSheets() >= 5);
            assertEquals("财务总览", workbook.getSheetAt(0).getSheetName());
            var names = new java.util.ArrayList<String>();
            for (int index = 0; index < workbook.getNumberOfSheets(); index++) {
                names.add(workbook.getSheetName(index));
            }
            assertTrue(names.contains("分类统计"));
            assertTrue(names.contains("成员统计"));
            assertTrue(names.contains("账户资金流"));
            assertTrue(names.contains("年度趋势"));
            assertTrue(names.contains("账单明细"));
            assertEquals("收入", workbook.getSheetAt(0).getRow(4).getCell(0).getStringCellValue());
            var detailSheet = workbook.getSheet("账单明细");
            assertTrue(detailSheet.getLastRowNum() >= 4, "明细 Sheet 必须包含数据行");
            assertEquals("时间", detailSheet.getRow(2).getCell(0).getStringCellValue());
        }

        ReportExportService.ExportResult second = exporter.exportCsv(report, dir);
        assertFalse(second.file().equals(csv.file()), "导出不能覆盖已有文件");
        org.junit.jupiter.api.Assertions.assertEquals("'=1+1",
                ReportExportService.safeText("=1+1"), "CSV 公式注入防护");
        org.junit.jupiter.api.Assertions.assertEquals("正常名称",
                ReportExportService.safeText("正常名称"));
    }
}
