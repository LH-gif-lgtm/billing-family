package com.billing.ui.report;

import com.billing.app.AppContext;
import com.billing.report.AccountFlowReport;
import com.billing.report.AnnualReport;
import com.billing.report.BudgetAttributionReport;
import com.billing.report.BudgetVarianceReport;
import com.billing.report.CategoryReport;
import com.billing.report.ExpenseStructureReport;
import com.billing.report.MemberReport;
import com.billing.report.ReportComparison;
import com.billing.report.ReportPackage;
import com.billing.report.ReportResult;
import com.billing.report.SavingsReport;
import com.billing.report.StructuralReport;
import com.billing.report.TimeDistributionReport;
import com.billing.ui.UiErrors;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.application.Platform;
import javafx.print.PageLayout;
import javafx.print.PrinterJob;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.stage.Stage;
import javafx.stage.Window;

/**
 * 专业报表 A4 多页打印与预览。
 *
 * <p>分页是显式的：先按打印区域计算每页行数，再生成带页眉/页脚/页码的多个页面节点；
 * 一个表格跨页时下一页重复列标题并标注“（续）”。PDF 不引入第三方库，由 Windows
 * “Microsoft Print to PDF”打印机完成；相关安全评估见 H3 文档。
 */
public final class ReportPrintService {

    private static final String FONT_FAMILY = "Microsoft YaHei UI";
    private static final double NOMINAL_A4_WIDTH = 523;
    private static final double NOMINAL_A4_HEIGHT = 760;

    private ReportPrintService() {
    }

    /** 打印范围。当前页签只包含该页签对应的报表章节；完整报告保留原有全部章节。 */
    public enum PrintTab {
        OVERVIEW("财务总览"),
        CATEGORY("分类分析"),
        MEMBER("成员分析"),
        STRUCTURE("结构分析"),
        ACCOUNT("账户分析"),
        BUDGET("预算分析"),
        ANNUAL("年度报告"),
        FULL("完整报告（全部页签）");

        private final String label;

        PrintTab(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /** 打开完整报告打印预览；保留旧调用入口。 */
    public static void print(Window owner, ReportPackage report) {
        print(owner, report, PrintTab.FULL);
    }

    /** 打开指定范围的报表打印预览；用户确认后进入系统打印对话框。 */
    public static void print(Window owner, ReportPackage report, PrintTab tab) {
        print(owner, report, tab, () -> true);
    }

    /**
     * 打开指定范围的报表打印预览。
     *
     * @param stillAuthorized 点击“打印…”时再次校验身份/权限/数据版本；返回 false 时拒绝打印
     */
    public static void print(Window owner, ReportPackage report, PrintTab tab,
            java.util.function.BooleanSupplier stillAuthorized) {
        PrinterJob job = PrinterJob.createPrinterJob();
        PageLayout layout = job == null ? null : job.getJobSettings().getPageLayout();
        double width = layout == null ? NOMINAL_A4_WIDTH : layout.getPrintableWidth();
        double height = layout == null ? NOMINAL_A4_HEIGHT : layout.getPrintableHeight();
        LocalDateTime generatedAt = report.summary().metadata() == null
                ? LocalDateTime.now() : report.summary().metadata().generatedAt();
        List<Node> pages = buildPages(report, width, height, generatedAt, tab);
        showPreview(owner, report, pages, job, generatedAt, tab, stillAuthorized);
    }

    /** 供测试或无界面调用的页面节点构造；不创建 PrinterJob。 */
    static List<Node> buildPages(ReportPackage report, double width, double height,
            LocalDateTime generatedAt) {
        return buildPages(report, width, height, generatedAt, PrintTab.FULL);
    }

    static List<Node> buildPages(ReportPackage report, double width, double height,
            LocalDateTime generatedAt, PrintTab tab) {
        List<ReportPrintPaginator.Section> sections = sections(report, tab);
        int rowsPerPage = Math.max(6, Math.min(18, (int) ((height - 150) / 18)));
        List<ReportPrintPaginator.Page> pages = ReportPrintPaginator.paginate(sections,
                rowsPerPage, 7);
        List<Node> nodes = new ArrayList<>();
        for (int index = 0; index < pages.size(); index++) {
            nodes.add(renderPage(report, pages.get(index), width, height, index + 1,
                    pages.size(), generatedAt));
        }
        return nodes;
    }

    static List<ReportPrintPaginator.Section> sections(ReportPackage report) {
        return sections(report, PrintTab.FULL);
    }

    static List<ReportPrintPaginator.Section> sections(ReportPackage report, PrintTab tab) {
        List<ReportPrintPaginator.Section> sections = new ArrayList<>();
        switch (tab) {
            case FULL -> {
                addOverview(sections, report);
                addStructure(sections, report);
                addCategories(sections, "支出分类", report.expenseCategories());
                addCategories(sections, "收入分类", report.incomeCategories());
                addMembers(sections, report.members());
                addAccounts(sections, report.accounts());
                addBudget(sections, report.budget());
                addTime(sections, report.structural());
                addAttribution(sections, report.structural());
                addAnnual(sections, report.annual());
            }
            case OVERVIEW -> addOverview(sections, report);
            case CATEGORY -> {
                addCategories(sections, "支出分类", report.expenseCategories());
                addCategories(sections, "收入分类", report.incomeCategories());
            }
            case MEMBER -> {
                addMembers(sections, report.members());
                addMemberCategories(sections, report.memberCategories());
            }
            case STRUCTURE -> {
                addStructure(sections, report);
                addTime(sections, report.structural());
                addAttribution(sections, report.structural());
            }
            case ACCOUNT -> addAccounts(sections, report.accounts());
            case BUDGET -> addBudget(sections, report.budget());
            case ANNUAL -> addAnnual(sections, report.annual());
        }
        return sections;
    }

    private static void addOverview(List<ReportPrintPaginator.Section> sections,
            ReportPackage report) {
        if (report.summary().data() == null) {
            return;
        }
        var data = report.summary().data();
        List<ReportPrintPaginator.Column> columns = List.of(
                new ReportPrintPaginator.Column("指标", 0.55, false),
                new ReportPrintPaginator.Column("值", 0.45, false));
        List<ReportPrintPaginator.Row> rows = new ArrayList<>();
        rows.add(row("收入", data.totals().income().format()));
        rows.add(row("支出", data.totals().expense().format()));
        rows.add(row("结余", data.totals().net().format()));
        rows.add(row("收支笔数", Long.toString(data.totals().totalCount())));
        rows.add(row("平均收入", data.averageIncome().format()));
        rows.add(row("平均支出", data.averageExpense().format()));
        SavingsReport savings = data.savings();
        rows.add(row("储蓄率", savings.available()
                ? basisPoints(savings.savingsRateBasisPoints()) : "不可用（没有收入）"));
        addComparison(rows, data.comparison());
        sections.add(new ReportPrintPaginator.Section("财务总览", columns, rows));
    }

    private static void addStructure(List<ReportPrintPaginator.Section> sections,
            ReportPackage report) {
        if (report.structural().data() == null) {
            return;
        }
        StructuralReport structural = report.structural().data();
        ExpenseStructureReport structure = structural.expenseStructure();
        List<ReportPrintPaginator.Column> columns = List.of(
                new ReportPrintPaginator.Column("固定账单", 0.35, false),
                new ReportPrintPaginator.Column("分类", 0.30, false),
                new ReportPrintPaginator.Column("金额", 0.20, true),
                new ReportPrintPaginator.Column("笔数", 0.15, false));
        List<ReportPrintPaginator.Row> rows = new ArrayList<>();
        rows.add(row("固定支出合计", "", structure.fixedExpense().format(),
                Long.toString(structure.fixedCount())));
        rows.add(row("弹性支出合计", "", structure.variableExpense().format(),
                Long.toString(structure.variableCount())));
        for (ExpenseStructureReport.FixedItem item : structure.fixedItems()) {
            rows.add(row(item.ruleName(), item.categoryPath(), item.amount().format(),
                    Long.toString(item.count())));
        }
        sections.add(new ReportPrintPaginator.Section("固定 / 弹性支出", columns, rows));
    }

    private static void addCategories(List<ReportPrintPaginator.Section> sections, String title,
            ReportResult<CategoryReport> result) {
        if (result.data() == null || result.data().rows().isEmpty()) {
            return;
        }
        List<ReportPrintPaginator.Column> columns = List.of(
                new ReportPrintPaginator.Column("分类", 0.45, false),
                new ReportPrintPaginator.Column("金额", 0.22, true),
                new ReportPrintPaginator.Column("占比", 0.15, false),
                new ReportPrintPaginator.Column("笔数", 0.18, false));
        List<ReportPrintPaginator.Row> rows = result.data().rows().stream()
                .map(row -> row(row.path(), row.amount().format(),
                        basisPoints(row.shareBasisPoints()), Long.toString(row.count())))
                .toList();
        sections.add(new ReportPrintPaginator.Section(title, columns, rows));
    }

    private static void addMembers(List<ReportPrintPaginator.Section> sections,
            ReportResult<MemberReport> result) {
        if (result.data() == null || result.data().rows().isEmpty()) {
            return;
        }
        List<ReportPrintPaginator.Column> columns = List.of(
                new ReportPrintPaginator.Column("成员", 0.28, false),
                new ReportPrintPaginator.Column("收入", 0.18, true),
                new ReportPrintPaginator.Column("支出", 0.18, true),
                new ReportPrintPaginator.Column("结余", 0.18, true),
                new ReportPrintPaginator.Column("支出占比", 0.18, false));
        List<ReportPrintPaginator.Row> rows = result.data().rows().stream()
                .map(row -> row(row.name(), row.income().format(), row.expense().format(),
                        row.net().format(), basisPoints(row.shareBasisPoints())))
                .toList();
        sections.add(new ReportPrintPaginator.Section("成员分析", columns, rows));
    }

    private static void addMemberCategories(List<ReportPrintPaginator.Section> sections,
            ReportResult<com.billing.report.MemberCategoryReport> result) {
        if (result.data() == null || result.data().rows().isEmpty()) {
            return;
        }
        List<ReportPrintPaginator.Column> columns = List.of(
                new ReportPrintPaginator.Column("成员", 0.22, false),
                new ReportPrintPaginator.Column("分类", 0.38, false),
                new ReportPrintPaginator.Column("金额", 0.20, true),
                new ReportPrintPaginator.Column("笔数", 0.10, false),
                new ReportPrintPaginator.Column("占比", 0.10, false));
        List<ReportPrintPaginator.Row> rows = result.data().rows().stream()
                .map(row -> row(row.memberName(), row.categoryPath(), row.amount().format(),
                        Long.toString(row.count()), basisPoints(row.shareBasisPoints())))
                .toList();
        sections.add(new ReportPrintPaginator.Section("成员 × 分类", columns, rows));
    }

    private static void addAccounts(List<ReportPrintPaginator.Section> sections,
            ReportResult<AccountFlowReport> result) {
        if (result.data() == null || result.data().rows().isEmpty()) {
            return;
        }
        List<ReportPrintPaginator.Column> columns = List.of(
                new ReportPrintPaginator.Column("账户", 0.22, false),
                new ReportPrintPaginator.Column("收入", 0.13, true),
                new ReportPrintPaginator.Column("支出", 0.13, true),
                new ReportPrintPaginator.Column("转入", 0.12, true),
                new ReportPrintPaginator.Column("转出", 0.12, true),
                new ReportPrintPaginator.Column("调整", 0.11, true),
                new ReportPrintPaginator.Column("可见流水", 0.17, false));
        List<ReportPrintPaginator.Row> rows = result.data().rows().stream()
                .map(row -> row(row.accountName(), row.income().format(), row.expense().format(),
                        row.transferIn().format(), row.transferOut().format(),
                        row.adjustment().format(),
                        row.periodComplete() ? "完整" : "仅可见"))
                .toList();
        sections.add(new ReportPrintPaginator.Section("账户可见资金流", columns, rows));
    }

    private static void addBudget(List<ReportPrintPaginator.Section> sections,
            ReportResult<BudgetVarianceReport> result) {
        if (result.data() == null || result.data().rows().isEmpty()) {
            return;
        }
        List<ReportPrintPaginator.Column> columns = List.of(
                new ReportPrintPaginator.Column("预算", 0.30, false),
                new ReportPrintPaginator.Column("预算额", 0.18, true),
                new ReportPrintPaginator.Column("已用", 0.18, true),
                new ReportPrintPaginator.Column("剩余", 0.18, true),
                new ReportPrintPaginator.Column("状态", 0.16, false));
        List<ReportPrintPaginator.Row> rows = result.data().rows().stream()
                .map(row -> row(row.name(), row.budget().format(), row.used().format(),
                        row.remaining().format(), row.level().label()))
                .toList();
        sections.add(new ReportPrintPaginator.Section("预算执行", columns, rows));
    }

    private static void addTime(List<ReportPrintPaginator.Section> sections,
            ReportResult<StructuralReport> result) {
        if (result.data() == null) {
            return;
        }
        TimeDistributionReport time = result.data().timeDistribution();
        List<ReportPrintPaginator.Column> columns = List.of(
                new ReportPrintPaginator.Column("分组", 0.28, false),
                new ReportPrintPaginator.Column("金额", 0.28, true),
                new ReportPrintPaginator.Column("笔数", 0.18, false),
                new ReportPrintPaginator.Column("占比", 0.26, false));
        sections.add(new ReportPrintPaginator.Section("消费时间 · 星期",
                columns, time.byWeekday().stream()
                        .map(bucket -> row(bucket.label(), bucket.amount().format(),
                                Long.toString(bucket.count()), basisPoints(bucket.shareBasisPoints())))
                        .toList()));
        sections.add(new ReportPrintPaginator.Section("消费时间 · 小时",
                columns, time.byHour().stream()
                        .map(bucket -> row(bucket.label(), bucket.amount().format(),
                                Long.toString(bucket.count()), basisPoints(bucket.shareBasisPoints())))
                        .toList()));
        sections.add(new ReportPrintPaginator.Section("消费时间 · 月内日",
                columns, time.byMonthDay().stream()
                        .map(bucket -> row(bucket.label(), bucket.amount().format(),
                                Long.toString(bucket.count()), basisPoints(bucket.shareBasisPoints())))
                        .toList()));
    }

    private static void addAttribution(List<ReportPrintPaginator.Section> sections,
            ReportResult<StructuralReport> result) {
        if (result.data() == null) {
            return;
        }
        BudgetAttributionReport attribution = result.data().budgetAttribution();
        if (!attribution.available() || attribution.rows().isEmpty()) {
            return;
        }
        List<ReportPrintPaginator.Column> columns = List.of(
                new ReportPrintPaginator.Column("预算", 0.24, false),
                new ReportPrintPaginator.Column("维度", 0.12, false),
                new ReportPrintPaginator.Column("名称", 0.28, false),
                new ReportPrintPaginator.Column("支出", 0.20, true),
                new ReportPrintPaginator.Column("占已用", 0.16, false));
        List<ReportPrintPaginator.Row> rows = new ArrayList<>();
        for (BudgetAttributionReport.Overrun overrun : attribution.rows()) {
            for (BudgetAttributionReport.Contribution item : overrun.categories()) {
                rows.add(row(overrun.name(), "分类", item.name(), item.spent().format(),
                        basisPoints(item.shareBasisPoints())));
            }
            for (BudgetAttributionReport.Contribution item : overrun.members()) {
                rows.add(row(overrun.name(), "成员", item.name(), item.spent().format(),
                        basisPoints(item.shareBasisPoints())));
            }
        }
        sections.add(new ReportPrintPaginator.Section("预算超支构成", columns, rows));
    }

    private static void addAnnual(List<ReportPrintPaginator.Section> sections,
            ReportResult<AnnualReport> result) {
        if (result.data() == null) {
            return;
        }
        List<ReportPrintPaginator.Column> columns = List.of(
                new ReportPrintPaginator.Column("月份", 0.25, false),
                new ReportPrintPaginator.Column("收入", 0.25, true),
                new ReportPrintPaginator.Column("支出", 0.25, true),
                new ReportPrintPaginator.Column("结余", 0.25, true));
        List<ReportPrintPaginator.Row> rows = result.data().months().stream()
                .map(month -> row(month.label(), month.totals().income().format(),
                        month.totals().expense().format(), month.totals().net().format()))
                .toList();
        sections.add(new ReportPrintPaginator.Section("年度月度趋势", columns, rows));
    }

    private static void addComparison(List<ReportPrintPaginator.Row> rows,
            ReportComparison comparison) {
        if (comparison == null
                || comparison.availability() == ReportComparison.Availability.NOT_REQUESTED) {
            return;
        }
        rows.add(row("比较期", comparison.previousRange() == null ? "—"
                : comparison.previousRange().label()));
        rows.add(row("支出差额", comparison.expenseDelta().format()));
    }

    private static ReportPrintPaginator.Row row(String... cells) {
        return new ReportPrintPaginator.Row(List.of(cells));
    }

    private static String basisPoints(long value) {
        return (value / 100) + "%";
    }

    private static Node renderPage(ReportPackage report, ReportPrintPaginator.Page page,
            double width, double height, int pageNumber, int pageCount,
            LocalDateTime generatedAt) {
        VBox root = new VBox(4);
        root.setPrefSize(width, height);
        root.setMinSize(width, height);
        root.setMaxSize(width, height);
        root.setPadding(new Insets(0, 2, 0, 2));
        root.setStyle("-fx-background-color: white;");
        Label title = label("Billing 专业财务报表", 16, true);
        Label subtitle = label(metadataLine(report), 9, false);
        HBox pageHeader = new HBox(8, title, spacer(), subtitle);
        pageHeader.setAlignment(Pos.BOTTOM_LEFT);
        root.getChildren().add(pageHeader);
        for (ReportPrintPaginator.Chunk chunk : page.chunks()) {
            root.getChildren().add(renderChunk(chunk, width));
        }
        Region flexible = new Region();
        VBox.setVgrow(flexible, Priority.ALWAYS);
        root.getChildren().add(flexible);
        Label footer = label(String.format("第 %d / %d 页 · 生成 %s · 仅包含当前身份可见数据",
                pageNumber, pageCount, generatedAt), 8, false);
        footer.setMaxWidth(Double.MAX_VALUE);
        footer.setAlignment(Pos.CENTER_RIGHT);
        root.getChildren().add(footer);
        return root;
    }

    private static Node renderChunk(ReportPrintPaginator.Chunk chunk, double width) {
        VBox box = new VBox(2);
        box.getChildren().add(label(chunk.title(), 11, true));
        box.getChildren().add(renderColumns(chunk.columns(), width));
        for (ReportPrintPaginator.Row row : chunk.rows()) {
            box.getChildren().add(renderDataRow(chunk.columns(), row, width));
        }
        return box;
    }

    private static HBox renderColumns(List<ReportPrintPaginator.Column> columns, double width) {
        HBox row = new HBox();
        row.setStyle("-fx-background-color: #E8EDF3; -fx-border-color: transparent transparent #B8C2CC transparent;");
        row.setMinHeight(18);
        double layoutWeight = layoutWeight(columns);
        for (ReportPrintPaginator.Column column : columns) {
            Label cell = label(column.title(), 8, true);
            sizeCell(cell, width, column.weight() / layoutWeight);
            cell.setAlignment(column.rightAligned() ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
            row.getChildren().add(cell);
        }
        return row;
    }

    private static HBox renderDataRow(List<ReportPrintPaginator.Column> columns,
            ReportPrintPaginator.Row data, double width) {
        HBox row = new HBox();
        row.setMinHeight(17);
        double layoutWeight = layoutWeight(columns);
        for (int index = 0; index < columns.size(); index++) {
            String value = index < data.cells().size() ? data.cells().get(index) : "";
            Label cell = label(value, 8, false);
            sizeCell(cell, width, columns.get(index).weight() / layoutWeight);
            cell.setAlignment(columns.get(index).rightAligned() ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
            row.getChildren().add(cell);
        }
        return row;
    }

    private static double layoutWeight(List<ReportPrintPaginator.Column> columns) {
        double weight = 0;
        for (ReportPrintPaginator.Column column : columns) {
            weight += column.weight();
        }
        return weight;
    }

    private static void sizeCell(Label cell, double width, double weight) {        double cellWidth = Math.max(20, (width - 8) * weight);
        cell.setPrefWidth(cellWidth);
        cell.setMinWidth(cellWidth);
        cell.setMaxWidth(cellWidth);
        cell.setTextOverrun(OverrunStyle.ELLIPSIS);
        cell.setWrapText(false);
    }

    private static Label label(String text, double size, boolean bold) {
        Label label = new Label(text);
        label.setFont(Font.font(FONT_FAMILY, bold ? FontWeight.BOLD : FontWeight.NORMAL, size));
        label.setMinWidth(0);
        return label;
    }

    private static Region spacer() {
        Region region = new Region();
        HBox.setHgrow(region, Priority.ALWAYS);
        return region;
    }

    private static String metadataLine(ReportPackage report) {
        if (report.summary().metadata() == null) {
            return "";
        }
        var meta = report.summary().metadata();
        return meta.title() + " · " + meta.range().label()
                + (meta.comparisonRange() == null ? "" : " · 对比 " + meta.comparisonRange().label());
    }

    private static void showPreview(Window owner, ReportPackage report, List<Node> pages,
            PrinterJob job, LocalDateTime generatedAt, PrintTab tab,
            java.util.function.BooleanSupplier stillAuthorized) {
        Stage stage = new Stage();
        if (owner != null) {
            stage.initOwner(owner);
        }
        stage.setTitle("打印预览 - Billing " + tab.label());
        // 预览是模型窗口。身份切换/退出、或本进程内授权变化时必须立即关闭，
        // 避免旧身份的报表快照继续可见。
        AutoCloseable identityGuard = null;
        AutoCloseable permissionGuard = null;
        try {
            var session = AppContext.current().services().securitySession();
            identityGuard = session.onClearSensitiveState(() -> Platform.runLater(stage::close));
            permissionGuard = session.onPermissionChanged(() -> Platform.runLater(stage::close));
        } catch (RuntimeException ignored) {
            // 无应用上下文（例如纯渲染测试）时没有可注册的会话，不影响预览本身。
        }
        final AutoCloseable identity = identityGuard;
        final AutoCloseable permission = permissionGuard;
        VBox pageList = new VBox(12);
        pageList.setPadding(new Insets(16));
        pageList.setStyle("-fx-background-color: #DDE3E8;");
        for (Node page : pages) {
            StackPane wrapper = new StackPane(page);
            wrapper.setStyle("-fx-background-color: white; -fx-effect: dropshadow(gaussian, rgba(0,0,0,0.18), 8, 0, 0, 2);");
            wrapper.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
            pageList.getChildren().add(wrapper);
        }
        ScrollPane scroll = new ScrollPane(pageList);
        scroll.setFitToWidth(true);
        scroll.setPannable(true);
        Button print = new Button("打印…");
        Button close = new Button("关闭");
        HBox actions = new HBox(10, print, close);
        actions.setAlignment(Pos.CENTER_RIGHT);
        actions.setPadding(new Insets(8, 16, 12, 16));
        final boolean[] printed = {false};
        print.setOnAction(event -> {
            try {
                if (!stillAuthorized.getAsBoolean()) {
                    throw new com.billing.infra.BusinessException("权限或数据已变化，不能继续打印。",
                            "请关闭预览并重新加载报表后再打印。");
                }
                if (job == null) {
                    throw new com.billing.infra.BusinessException("当前没有可用打印机。",
                            "请先安装打印机，或使用系统「Microsoft Print to PDF」。");
                }
                if (!job.showPrintDialog(owner)) {
                    return;
                }
                PageLayout layout = job.getJobSettings().getPageLayout();
                List<Node> actualPages = buildPages(report, layout.getPrintableWidth(),
                        layout.getPrintableHeight(), generatedAt);
                for (Node page : actualPages) {
                    if (!job.printPage(layout, page)) {
                        throw new com.billing.infra.BusinessException("打印没有完成。",
                                "请检查打印机状态后重试。");
                    }
                }
                if (!job.endJob()) {
                    throw new com.billing.infra.BusinessException("打印任务结束失败。",
                            "请检查打印机状态后重试。");
                }
                printed[0] = true;
                stage.close();
            } catch (RuntimeException failure) {
                UiErrors.show(stage, failure);
            }
        });
        close.setOnAction(event -> stage.close());
        stage.setOnHidden(event -> {
            closeQuietly(identity);
            closeQuietly(permission);
            if (job != null && !printed[0]) {
                job.endJob();
            }
        });
        VBox root = new VBox(scroll, actions);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        stage.setScene(new javafx.scene.Scene(root, 900, 900));
        stage.show();
    }

    private static void closeQuietly(AutoCloseable guard) {
        if (guard == null) {
            return;
        }
        try {
            guard.close();
        } catch (Exception ignored) {
            // 监听器已随窗口关闭失效；取消失败不影响数据安全。
        }
    }
}
