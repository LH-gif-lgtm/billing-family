package com.billing.service;

import com.billing.domain.Money;
import com.billing.report.AccountFlowReport;
import com.billing.report.AnnualReport;
import com.billing.report.BudgetAttributionReport;
import com.billing.report.BudgetVarianceReport;
import com.billing.report.CategoryReport;
import com.billing.report.ExpenseStructureReport;
import com.billing.report.MemberCategoryReport;
import com.billing.report.MemberReport;
import com.billing.report.ReportComparison;
import com.billing.report.ReportDetailReport;
import com.billing.report.ReportPackage;
import com.billing.report.ReportResult;
import com.billing.report.ReportStatus;
import com.billing.report.ReportSummary;
import com.billing.report.SavingsReport;
import com.billing.report.StructuralReport;
import com.billing.report.TimeDistributionReport;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;

/**
 * 专业报表导出。只写报表模型，不查询数据库；调用方必须传入已按 actor 装载的结果包。
 * CSV 带 BOM；XLSX 多 Sheet、金额数字格、冻结表头、不覆盖已有文件。
 */
public final class ReportExportService {

    public record ExportResult(Path file, int rows) {
        public String describe() {
            return "已导出报表 " + rows + " 行到 " + file.getFileName();
        }
    }

    public ExportResult exportCsv(ReportPackage report, Path directory) {
        Path file = ExportService.uniqueFile(directory, baseName(), ".csv");
        List<List<String>> rows = csvRows(report);
        try (OutputStream output = Files.newOutputStream(file);
             BufferedWriter writer = new BufferedWriter(
                     new OutputStreamWriter(output, StandardCharsets.UTF_8))) {
            writer.write('\uFEFF');
            for (List<String> row : rows) {
                writer.write(ExportService.csvLine(row));
            }
        } catch (IOException e) {
            throw new com.billing.infra.BusinessException("导出报表失败：" + e.getMessage(),
                    "请确认导出目录可写、磁盘空间充足。");
        }
        return new ExportResult(file, Math.max(0, rows.size() - 1));
    }

    public ExportResult exportXlsx(ReportPackage report, Path directory) {
        return exportXlsx(report, null, directory);
    }

    /**
     * 导出 XLSX；{@code details} 不为 null 时增加“账单明细”Sheet。
     * 明细必须由调用方用当前 actor 的授权查询装载，导出服务本身不查库。
     */
    public ExportResult exportXlsx(ReportPackage report, ReportDetailReport details,
            Path directory) {
        Path file = ExportService.uniqueFile(directory, baseName(), ".xlsx");
        int rows = 0;
        try (SXSSFWorkbook workbook = new SXSSFWorkbook(100)) {
            CellStyle header = headerStyle(workbook);
            CellStyle money = moneyStyle(workbook);
            rows += writeOverview(workbook, report, header, money);
            rows += writeCategories(workbook, report, header, money);
            rows += writeMembers(workbook, report, header, money);
            rows += writeStructure(workbook, report, header, money);
            rows += writeAccounts(workbook, report, header, money);
            rows += writeBudget(workbook, report, header, money);
            rows += writeAnnual(workbook, report, header, money);
            if (details != null) {
                rows += writeDetails(workbook, details, header, money);
            }
            try (OutputStream output = Files.newOutputStream(file)) {
                workbook.write(output);
            }
            workbook.dispose();
        } catch (IOException e) {
            throw new com.billing.infra.BusinessException("导出报表失败：" + e.getMessage(),
                    "请确认导出目录可写、磁盘空间充足。");
        }
        return new ExportResult(file, rows);
    }

    private List<List<String>> csvRows(ReportPackage report) {
        List<List<String>> rows = new ArrayList<>();
        add(rows, "专业财务报表");
        var summary = report.summary();
        if (summary.metadata() != null) {
            add(rows, "报表", summary.metadata().title());
            add(rows, "范围", summary.metadata().range().label());
            add(rows, "比较期", summary.metadata().comparisonRange() == null ? ""
                    : summary.metadata().comparisonRange().label());
            add(rows, "统计口径", summary.metadata().statisticalBasis());
            add(rows, "可见范围", summary.metadata().scopeNote());
            add(rows, "生成时间", summary.metadata().generatedAt().toString());
        }
        add(rows, "状态", status(summary.status()));
        if (summary.data() != null) {
            ReportSummary data = summary.data();
            add(rows, "收入", data.totals().income().toPlainString());
            add(rows, "支出", data.totals().expense().toPlainString());
            add(rows, "结余", data.totals().net().toPlainString());
            add(rows, "收支笔数", Long.toString(data.totals().totalCount()));
            add(rows, "平均收入", data.averageIncome().toPlainString());
            add(rows, "平均支出", data.averageExpense().toPlainString());
            add(rows, "储蓄率(万分比)",
                    Long.toString(data.savings().savingsRateBasisPoints()));
            add(rows, "储蓄率可用", Boolean.toString(data.savings().available()));
            addComparison(rows, data.comparison());
        }
        add(rows, "");
        add(rows, "支出分类", "分类", "金额", "占比(万分比)", "笔数", "上期金额", "变化%");
        addCategories(rows, report.expenseCategories());
        add(rows, "");
        add(rows, "收入分类", "分类", "金额", "占比(万分比)", "笔数", "上期金额", "变化%");
        addCategories(rows, report.incomeCategories());
        add(rows, "");
        add(rows, "成员", "成员", "收入", "支出", "结余", "支出占比(万分比)", "上期支出", "变化%");
        if (report.members().data() != null) {
            for (MemberReport.Row row : report.members().data().rows()) {
                add(rows, "成员", safeText(row.name()), row.income().toPlainString(), row.expense().toPlainString(),
                        row.net().toPlainString(), Long.toString(row.shareBasisPoints()),
                        row.previousExpense().toPlainString(), percent(row.changePercent()));
            }
        }
        add(rows, "");
        add(rows, "成员×分类", "成员", "分类", "金额", "笔数", "支出占比(万分比)");
        if (report.memberCategories().data() != null) {
            for (MemberCategoryReport.Row row : report.memberCategories().data().rows()) {
                add(rows, "成员×分类", safeText(row.memberName()), safeText(row.categoryPath()),
                        row.amount().toPlainString(), Long.toString(row.count()),
                        Long.toString(row.shareBasisPoints()));
            }
        }
        add(rows, "");
        add(rows, "结构分析");
        if (report.structural().data() != null) {
            StructuralReport structural = report.structural().data();
            ExpenseStructureReport structure = structural.expenseStructure();
            add(rows, "总支出", structure.totalExpense().toPlainString());
            add(rows, "固定支出", structure.fixedExpense().toPlainString());
            add(rows, "弹性支出", structure.variableExpense().toPlainString());
            add(rows, "固定支出占比(万分比)",
                    Long.toString(structure.fixedShareBasisPoints()));
            add(rows, "固定支出口径", structure.note());
            add(rows, "固定账单", "固定账单", "分类", "金额", "笔数");
            for (ExpenseStructureReport.FixedItem item : structure.fixedItems()) {
                add(rows, "固定支出", safeText(item.ruleName()), safeText(item.categoryPath()),
                        item.amount().toPlainString(), Long.toString(item.count()));
            }
            SavingsReport savings = structural.savings();
            add(rows, "储蓄率", savings.available()
                    ? Long.toString(savings.savingsRateBasisPoints()) : "不可用");
            add(rows, "储蓄率口径", savings.note());
            TimeDistributionReport time = structural.timeDistribution();
            add(rows, "时间维度", "分组", "金额", "笔数", "占比(万分比)");
            addTime(rows, "星期", time.byWeekday());
            addTime(rows, "小时", time.byHour());
            addTime(rows, "月内日", time.byMonthDay());
            add(rows, "时间口径", time.note());
            BudgetAttributionReport attribution = structural.budgetAttribution();
            add(rows, "预算超支", "预算", "维度", "名称", "支出", "占已用(万分比)");
            if (attribution.available()) {
                for (BudgetAttributionReport.Overrun overrun : attribution.rows()) {
                    for (BudgetAttributionReport.Contribution item : overrun.categories()) {
                        add(rows, "超支构成", safeText(overrun.name()), "分类",
                                safeText(item.name()), item.spent().toPlainString(),
                                Long.toString(item.shareBasisPoints()));
                    }
                    for (BudgetAttributionReport.Contribution item : overrun.members()) {
                        add(rows, "超支构成", safeText(overrun.name()), "成员",
                                safeText(item.name()), item.spent().toPlainString(),
                                Long.toString(item.shareBasisPoints()));
                    }
                }
            }
            add(rows, "预算超支口径", attribution.note());
        }
        add(rows, "");
        add(rows, "账户资金流", "账户", "类型", "收入", "支出", "转入", "转出", "调整", "笔数",
                "当前余额", "期间可见流水完整");
        if (report.accounts().data() != null) {
            for (AccountFlowReport.Row row : report.accounts().data().rows()) {
                add(rows, "账户", safeText(row.accountName()), row.typeLabel(), row.income().toPlainString(),
                        row.expense().toPlainString(), row.transferIn().toPlainString(),
                        row.transferOut().toPlainString(), row.adjustment().toPlainString(),
                        Long.toString(row.txnCount()), row.currentBalance().toPlainString(),
                        Boolean.toString(row.periodComplete()));
            }
        }
        add(rows, "");
        add(rows, "预算", "预算", "预算额", "已用", "剩余", "执行率(万分比)", "状态", "偏差");
        if (report.budget().data() != null) {
            for (BudgetVarianceReport.Row row : report.budget().data().rows()) {
                add(rows, "预算", safeText(row.name()), row.budget().toPlainString(), row.used().toPlainString(),
                        row.remaining().toPlainString(), Long.toString(row.ratioBasisPoints()),
                        row.level().label(), row.variance().toPlainString());
            }
        }
        add(rows, "");
        add(rows, "年度月度", "月份", "收入", "支出", "结余");
        if (report.annual().data() != null) {
            for (AnnualReport.MonthRow row : report.annual().data().months()) {
                add(rows, "年度", row.label(), row.totals().income().toPlainString(),
                        row.totals().expense().toPlainString(), row.totals().net().toPlainString());
            }
        }
        return rows;
    }

    private static void add(List<List<String>> rows, String... values) {
        rows.add(List.of(values));
    }

    private static void addComparison(List<List<String>> rows, ReportComparison comparison) {
        if (comparison == null || comparison.availability() == ReportComparison.Availability.NOT_REQUESTED) {
            return;
        }
        add(rows, "比较状态", comparison.availability().name());
        add(rows, "收入差额", comparison.incomeDelta().toPlainString());
        add(rows, "支出差额", comparison.expenseDelta().toPlainString());
        add(rows, "结余差额", comparison.netDelta().toPlainString());
        add(rows, "收入变化%", percent(comparison.incomePercent()));
        add(rows, "支出变化%", percent(comparison.expensePercent()));
    }

    private static void addCategories(List<List<String>> rows, ReportResult<CategoryReport> result) {
        if (result.data() == null) {
            return;
        }
        for (CategoryReport.Row row : result.data().rows()) {
            add(rows, "分类", safeText(row.path()), row.amount().toPlainString(),
                    Long.toString(row.shareBasisPoints()), Long.toString(row.count()),
                    row.previousAmount().toPlainString(), percent(row.changePercent()));
        }
    }

    private static void addTime(List<List<String>> rows, String dimension,
            List<TimeDistributionReport.Bucket> buckets) {
        for (TimeDistributionReport.Bucket bucket : buckets) {
            add(rows, "时间分布", dimension, bucket.label(), bucket.amount().toPlainString(),
                    Long.toString(bucket.count()), Long.toString(bucket.shareBasisPoints()));
        }
    }

    private int writeOverview(SXSSFWorkbook workbook, ReportPackage report, CellStyle header,
            CellStyle money) {
        Sheet sheet = sheet(workbook, "财务总览");
        int rowIndex = 0;
        rowIndex = title(sheet, rowIndex, "专业财务报表");
        rowIndex = keyValue(sheet, rowIndex, "范围",
                report.summary().metadata() == null ? "" : report.summary().metadata().range().label());
        rowIndex = keyValue(sheet, rowIndex, "状态", status(report.summary().status()));
        if (report.summary().data() == null) {
            return rowIndex;
        }
        ReportSummary data = report.summary().data();
        rowIndex = tableHeader(sheet, rowIndex, header, "指标", "金额/数量");
        rowIndex = moneyRow(sheet, rowIndex, money, "收入", data.totals().income());
        rowIndex = moneyRow(sheet, rowIndex, money, "支出", data.totals().expense());
        rowIndex = moneyRow(sheet, rowIndex, money, "结余", data.totals().net());
        rowIndex = keyValue(sheet, rowIndex, "收支笔数", Long.toString(data.totals().totalCount()));
        rowIndex = moneyRow(sheet, rowIndex, money, "平均收入", data.averageIncome());
        rowIndex = moneyRow(sheet, rowIndex, money, "平均支出", data.averageExpense());
        rowIndex = keyValue(sheet, rowIndex, "储蓄率(万分比)",
                data.savings().available()
                        ? Long.toString(data.savings().savingsRateBasisPoints()) : "不可用");
        return rowIndex;
    }

    private int writeCategories(SXSSFWorkbook workbook, ReportPackage report, CellStyle header,
            CellStyle money) {
        Sheet sheet = sheet(workbook, "分类统计");
        int rowIndex = tableHeader(sheet, rowIndex(sheet), header, "方向", "分类", "金额", "占比(万分比)",
                "笔数", "上期金额", "变化%");
        rowIndex = categoryRows(sheet, rowIndex, money, "支出", report.expenseCategories());
        rowIndex = categoryRows(sheet, rowIndex, money, "收入", report.incomeCategories());
        return rowIndex;
    }

    private int categoryRows(Sheet sheet, int rowIndex, CellStyle money, String direction,
            ReportResult<CategoryReport> result) {
        if (result.data() == null) {
            return rowIndex;
        }
        for (CategoryReport.Row row : result.data().rows()) {
            Row excel = sheet.createRow(rowIndex++);
            excel.createCell(0).setCellValue(direction);
            excel.createCell(1).setCellValue(row.path());
            excel.createCell(2).setCellValue(row.amount().toYuan().doubleValue());
            excel.getCell(2).setCellStyle(money);
            excel.createCell(3).setCellValue(row.shareBasisPoints());
            excel.createCell(4).setCellValue(row.count());
            excel.createCell(5).setCellValue(row.previousAmount().toYuan().doubleValue());
            excel.getCell(5).setCellStyle(money);
            excel.createCell(6).setCellValue(percent(row.changePercent()));
        }
        return rowIndex;
    }

    private int writeMembers(SXSSFWorkbook workbook, ReportPackage report, CellStyle header,
            CellStyle money) {
        Sheet sheet = sheet(workbook, "成员统计");
        int rowIndex = tableHeader(sheet, rowIndex(sheet), header, "成员", "收入", "支出", "结余",
                "支出占比(万分比)", "上期支出", "变化%", "分类");
        if (report.members().data() != null) {
            for (MemberReport.Row row : report.members().data().rows()) {
                Row excel = sheet.createRow(rowIndex++);
                excel.createCell(0).setCellValue(row.name());
                excel.createCell(1).setCellValue(row.income().toYuan().doubleValue());
                excel.getCell(1).setCellStyle(money);
                excel.createCell(2).setCellValue(row.expense().toYuan().doubleValue());
                excel.getCell(2).setCellStyle(money);
                excel.createCell(3).setCellValue(row.net().toYuan().doubleValue());
                excel.getCell(3).setCellStyle(money);
                excel.createCell(4).setCellValue(row.shareBasisPoints());
                excel.createCell(5).setCellValue(row.previousExpense().toYuan().doubleValue());
                excel.getCell(5).setCellStyle(money);
                excel.createCell(6).setCellValue(percent(row.changePercent()));
                excel.createCell(7).setCellValue("");
            }
        }
        if (report.memberCategories().data() != null) {
            for (MemberCategoryReport.Row row : report.memberCategories().data().rows()) {
                Row excel = sheet.createRow(rowIndex++);
                excel.createCell(0).setCellValue(row.memberName());
                excel.createCell(1).setCellValue("");
                excel.createCell(2).setCellValue(row.amount().toYuan().doubleValue());
                excel.getCell(2).setCellStyle(money);
                excel.createCell(3).setCellValue("");
                excel.createCell(4).setCellValue(row.shareBasisPoints());
                excel.createCell(7).setCellValue(row.categoryPath());
            }
        }
        return rowIndex;
    }

    private int writeStructure(SXSSFWorkbook workbook, ReportPackage report, CellStyle header,
            CellStyle money) {
        Sheet sheet = sheet(workbook, "结构分析");
        int rowIndex = title(sheet, 0, "固定/弹性支出与储蓄率");
        if (report.structural().data() == null) {
            return rowIndex;
        }
        StructuralReport structural = report.structural().data();
        ExpenseStructureReport structure = structural.expenseStructure();
        rowIndex = moneyRow(sheet, rowIndex, money, "总支出", structure.totalExpense());
        rowIndex = moneyRow(sheet, rowIndex, money, "固定支出", structure.fixedExpense());
        rowIndex = moneyRow(sheet, rowIndex, money, "弹性支出", structure.variableExpense());
        rowIndex = keyValue(sheet, rowIndex, "固定支出占比(万分比)",
                Long.toString(structure.fixedShareBasisPoints()));
        rowIndex = keyValue(sheet, rowIndex, "固定支出口径", structure.note());
        rowIndex = tableHeader(sheet, rowIndex, header, "固定账单", "分类", "金额", "笔数");
        for (ExpenseStructureReport.FixedItem item : structure.fixedItems()) {
            Row excel = sheet.createRow(rowIndex++);
            excel.createCell(0).setCellValue(item.ruleName());
            excel.createCell(1).setCellValue(item.categoryPath());
            excel.createCell(2).setCellValue(item.amount().toYuan().doubleValue());
            excel.getCell(2).setCellStyle(money);
            excel.createCell(3).setCellValue(item.count());
        }
        SavingsReport savings = structural.savings();
        rowIndex = keyValue(sheet, rowIndex, "储蓄率(万分比)",
                savings.available() ? Long.toString(savings.savingsRateBasisPoints()) : "不可用");
        rowIndex = keyValue(sheet, rowIndex, "储蓄率口径", savings.note());

        TimeDistributionReport time = structural.timeDistribution();
        rowIndex = tableHeader(sheet, rowIndex, header, "时间维度", "分组", "金额", "笔数",
                "占比(万分比)");
        rowIndex = timeRows(sheet, rowIndex, money, "星期", time.byWeekday());
        rowIndex = timeRows(sheet, rowIndex, money, "小时", time.byHour());
        rowIndex = timeRows(sheet, rowIndex, money, "月内日", time.byMonthDay());
        rowIndex = keyValue(sheet, rowIndex, "时间口径", time.note());

        BudgetAttributionReport attribution = structural.budgetAttribution();
        rowIndex = tableHeader(sheet, rowIndex, header, "预算", "维度", "名称", "支出",
                "占已用(万分比)");
        if (attribution.available()) {
            for (BudgetAttributionReport.Overrun overrun : attribution.rows()) {
                for (BudgetAttributionReport.Contribution item : overrun.categories()) {
                    rowIndex = contributionRow(sheet, rowIndex, money, overrun.name(),
                            "分类", item);
                }
                for (BudgetAttributionReport.Contribution item : overrun.members()) {
                    rowIndex = contributionRow(sheet, rowIndex, money, overrun.name(),
                            "成员", item);
                }
            }
        }
        return rowIndex;
    }

    private static int timeRows(Sheet sheet, int rowIndex, CellStyle money, String dimension,
            List<TimeDistributionReport.Bucket> buckets) {
        for (TimeDistributionReport.Bucket bucket : buckets) {
            Row excel = sheet.createRow(rowIndex++);
            excel.createCell(0).setCellValue(dimension);
            excel.createCell(1).setCellValue(bucket.label());
            excel.createCell(2).setCellValue(bucket.amount().toYuan().doubleValue());
            excel.getCell(2).setCellStyle(money);
            excel.createCell(3).setCellValue(bucket.count());
            excel.createCell(4).setCellValue(bucket.shareBasisPoints());
        }
        return rowIndex;
    }

    private static int contributionRow(Sheet sheet, int rowIndex, CellStyle money, String budget,
            String dimension, BudgetAttributionReport.Contribution item) {
        Row excel = sheet.createRow(rowIndex++);
        excel.createCell(0).setCellValue(budget);
        excel.createCell(1).setCellValue(dimension);
        excel.createCell(2).setCellValue(item.name());
        excel.createCell(3).setCellValue(item.spent().toYuan().doubleValue());
        excel.getCell(3).setCellStyle(money);
        excel.createCell(4).setCellValue(item.shareBasisPoints());
        return rowIndex;
    }

    private int writeAccounts(SXSSFWorkbook workbook, ReportPackage report, CellStyle header,
            CellStyle money) {
        Sheet sheet = sheet(workbook, "账户资金流");
        int rowIndex = tableHeader(sheet, rowIndex(sheet), header, "账户", "类型", "收入", "支出",
                "转入", "转出", "调整", "笔数", "当前余额", "期间可见流水完整");
        if (report.accounts().data() != null) {
            for (AccountFlowReport.Row row : report.accounts().data().rows()) {
                Row excel = sheet.createRow(rowIndex++);
                excel.createCell(0).setCellValue(row.accountName());
                excel.createCell(1).setCellValue(row.typeLabel());
                excel.createCell(2).setCellValue(row.income().toYuan().doubleValue());
                excel.getCell(2).setCellStyle(money);
                excel.createCell(3).setCellValue(row.expense().toYuan().doubleValue());
                excel.getCell(3).setCellStyle(money);
                excel.createCell(4).setCellValue(row.transferIn().toYuan().doubleValue());
                excel.getCell(4).setCellStyle(money);
                excel.createCell(5).setCellValue(row.transferOut().toYuan().doubleValue());
                excel.getCell(5).setCellStyle(money);
                excel.createCell(6).setCellValue(row.adjustment().toYuan().doubleValue());
                excel.getCell(6).setCellStyle(money);
                excel.createCell(7).setCellValue(row.txnCount());
                excel.createCell(8).setCellValue(row.currentBalance().toYuan().doubleValue());
                excel.getCell(8).setCellStyle(money);
                excel.createCell(9).setCellValue(row.periodComplete());
            }
        }
        return rowIndex;
    }

    private int writeBudget(SXSSFWorkbook workbook, ReportPackage report, CellStyle header,
            CellStyle money) {
        Sheet sheet = sheet(workbook, "预算分析");
        int rowIndex = tableHeader(sheet, rowIndex(sheet), header, "预算", "预算额", "已用", "剩余",
                "执行率(万分比)", "状态", "偏差");
        if (report.budget().data() != null) {
            for (BudgetVarianceReport.Row row : report.budget().data().rows()) {
                Row excel = sheet.createRow(rowIndex++);
                excel.createCell(0).setCellValue(row.name());
                excel.createCell(1).setCellValue(row.budget().toYuan().doubleValue());
                excel.getCell(1).setCellStyle(money);
                excel.createCell(2).setCellValue(row.used().toYuan().doubleValue());
                excel.getCell(2).setCellStyle(money);
                excel.createCell(3).setCellValue(row.remaining().toYuan().doubleValue());
                excel.getCell(3).setCellStyle(money);
                excel.createCell(4).setCellValue(row.ratioBasisPoints());
                excel.createCell(5).setCellValue(row.level().label());
                excel.createCell(6).setCellValue(row.variance().toYuan().doubleValue());
                excel.getCell(6).setCellStyle(money);
            }
        }
        return rowIndex;
    }

    private int writeDetails(SXSSFWorkbook workbook, ReportDetailReport details, CellStyle header,
            CellStyle money) {
        Sheet sheet = sheet(workbook, "账单明细");
        int rowIndex = title(sheet, 0, "授权账单明细");
        rowIndex = keyValue(sheet, rowIndex, "说明", details.note());
        rowIndex = tableHeader(sheet, rowIndex, header, "时间", "类型", "金额", "账户", "分类",
                "成员", "备注", "来源", "计入统计", "导入批次");
        for (ReportDetailReport.Row row : details.rows()) {
            Row excel = sheet.createRow(rowIndex++);
            excel.createCell(0).setCellValue(row.time().format(
                    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
            excel.createCell(1).setCellValue(row.typeLabel());
            excel.createCell(2).setCellValue(row.amount().toYuan().doubleValue());
            excel.getCell(2).setCellStyle(money);
            excel.createCell(3).setCellValue(safeText(row.accountPath()));
            excel.createCell(4).setCellValue(safeText(row.categoryPath()));
            excel.createCell(5).setCellValue(safeText(row.memberName()));
            excel.createCell(6).setCellValue(safeText(row.remark()));
            excel.createCell(7).setCellValue(row.source());
            excel.createCell(8).setCellValue(row.countsInStats());
            excel.createCell(9).setCellValue(row.importBatchId() == null
                    ? "" : Long.toString(row.importBatchId()));
        }
        return rowIndex;
    }

    private int writeAnnual(SXSSFWorkbook workbook, ReportPackage report, CellStyle header,
            CellStyle money) {
        Sheet sheet = sheet(workbook, "年度趋势");
        int rowIndex = tableHeader(sheet, rowIndex(sheet), header, "月份", "收入", "支出", "结余");
        if (report.annual().data() != null) {
            for (AnnualReport.MonthRow row : report.annual().data().months()) {
                Row excel = sheet.createRow(rowIndex++);
                excel.createCell(0).setCellValue(row.label());
                excel.createCell(1).setCellValue(row.totals().income().toYuan().doubleValue());
                excel.getCell(1).setCellStyle(money);
                excel.createCell(2).setCellValue(row.totals().expense().toYuan().doubleValue());
                excel.getCell(2).setCellStyle(money);
                excel.createCell(3).setCellValue(row.totals().net().toYuan().doubleValue());
                excel.getCell(3).setCellStyle(money);
            }
        }
        return rowIndex;
    }

    private static Sheet sheet(SXSSFWorkbook workbook, String name) {
        Sheet sheet = workbook.createSheet(name);
        sheet.createFreezePane(0, 1);
        sheet.setColumnWidth(0, 20 * 256);
        sheet.setColumnWidth(1, 18 * 256);
        return sheet;
    }

    private static int rowIndex(Sheet sheet) {
        return sheet.getLastRowNum() + 1;
    }

    private static int tableHeader(Sheet sheet, int rowIndex, CellStyle style, String... values) {
        Row row = sheet.createRow(rowIndex);
        for (int index = 0; index < values.length; index++) {
            row.createCell(index).setCellValue(values[index]);
            row.getCell(index).setCellStyle(style);
        }
        return rowIndex + 1;
    }

    private static int title(Sheet sheet, int rowIndex, String value) {
        Row row = sheet.createRow(rowIndex);
        row.createCell(0).setCellValue(value);
        return rowIndex + 1;
    }

    private static int keyValue(Sheet sheet, int rowIndex, String key, String value) {
        Row row = sheet.createRow(rowIndex);
        row.createCell(0).setCellValue(key);
        row.createCell(1).setCellValue(value == null ? "" : value);
        return rowIndex + 1;
    }

    private static int moneyRow(Sheet sheet, int rowIndex, CellStyle money, String key, Money value) {
        Row row = sheet.createRow(rowIndex);
        row.createCell(0).setCellValue(key);
        row.createCell(1).setCellValue(value.toYuan().doubleValue());
        row.getCell(1).setCellStyle(money);
        return rowIndex + 1;
    }

    private static CellStyle headerStyle(SXSSFWorkbook workbook) {
        CellStyle style = workbook.createCellStyle();
        Font font = workbook.createFont();
        font.setBold(true);
        style.setFont(font);
        style.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        return style;
    }

    private static CellStyle moneyStyle(SXSSFWorkbook workbook) {
        CellStyle style = workbook.createCellStyle();
        style.setDataFormat(workbook.createDataFormat().getFormat("#,##0.00"));
        return style;
    }

    private static String status(ReportStatus status) {
        return status == null ? "" : status.name();
    }

    /** 防止用户可控名称在 Excel/CSV 中被解释为公式；金额/日期列不经过这里。 */
    static String safeText(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        char first = value.charAt(0);
        return first == '=' || first == '+' || first == '-' || first == '@'
                ? "'" + value : value;
    }

    private static String percent(java.util.OptionalInt value) {
        return value.isPresent() ? (value.getAsInt() >= 0 ? "+" : "") + value.getAsInt() + "%" : "—";
    }

    private static String baseName() {
        LocalDateTime now = com.billing.infra.Formatters.now();
        return "报表_" + DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss").format(now);
    }
}
