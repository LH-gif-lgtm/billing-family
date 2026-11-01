package com.billing.ui.report;

import com.billing.domain.Money;
import com.billing.infra.BusinessException;
import com.billing.report.AccountFlowReport;
import com.billing.report.BudgetVarianceReport;
import com.billing.report.CategoryReport;
import com.billing.report.MemberReport;
import com.billing.report.ReportPackage;
import com.billing.report.ReportStatus;
import java.util.List;
import javafx.print.PageLayout;
import javafx.print.PrinterJob;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;
import javafx.stage.Window;

/** 一页式正式报表打印布局；PDF 由 Windows 的 Print to PDF 打印机完成，不引入第三方 PDF 库。 */
public final class ReportPrintService {

    private ReportPrintService() {
    }

    public static void print(Window owner, ReportPackage report) {
        Node node = build(report);
        PrinterJob job = PrinterJob.createPrinterJob();
        if (job == null) {
            throw new BusinessException("当前没有可用打印机。",
                    "请先安装或连接打印机；也可以使用系统「Microsoft Print to PDF」导出 PDF。");
        }
        if (!job.showPrintDialog(owner)) {
            return;
        }
        PageLayout layout = job.getJobSettings().getPageLayout();
        node.setStyle("-fx-padding: 24;");
        if (!job.printPage(layout, node) || !job.endJob()) {
            throw new BusinessException("打印没有完成。", "请检查打印机状态后重试。");
        }
    }

    /** 供打印与测试构造的可验证节点；不显示金额之外的业务逻辑。 */
    static VBox build(ReportPackage report) {
        VBox root = new VBox(6);
        root.setStyle("-fx-padding: 24; -fx-background-color: white;");
        Label title = label("Billing 专业财务报表", 18, true);
        root.getChildren().add(title);
        if (report.summary().metadata() != null) {
            var meta = report.summary().metadata();
            root.getChildren().add(label(meta.title() + " · " + meta.range().label(), 11, false));
            root.getChildren().add(label(meta.scopeNote(), 9, false));
            root.getChildren().add(label("生成时间：" + meta.generatedAt(), 9, false));
        }
        if (report.summary().data() != null) {
            var data = report.summary().data();
            root.getChildren().add(label(String.format("收入 %s    支出 %s    结余 %s    笔数 %d",
                    data.totals().income().format(), data.totals().expense().format(),
                    data.totals().net().format(), data.totals().totalCount()), 12, true));
        } else {
            root.getChildren().add(label("状态：" + status(report.summary().status()), 11, false));
        }
        addCategories(root, "支出分类", report.expenseCategories());
        addCategories(root, "收入分类", report.incomeCategories());
        addMembers(root, report.members());
        addAccounts(root, report.accounts());
        addBudget(root, report.budget());
        return root;
    }

    private static void addCategories(VBox root, String title,
            com.billing.report.ReportResult<CategoryReport> result) {
        if (result.data() == null) {
            return;
        }
        root.getChildren().add(label(title, 12, true));
        result.data().rows().stream().limit(10).forEach(row ->
                root.getChildren().add(label(String.format("%s  %s  %s  %d 笔",
                        row.path(), row.amount().format(),
                        (row.shareBasisPoints() / 100) + "%", row.count()), 9, false)));
    }

    private static void addMembers(VBox root,
            com.billing.report.ReportResult<MemberReport> result) {
        if (result.data() == null || result.data().rows().isEmpty()) {
            return;
        }
        root.getChildren().add(label("成员", 12, true));
        result.data().rows().stream().limit(10).forEach(row ->
                root.getChildren().add(label(String.format("%s  收入 %s  支出 %s  结余 %s",
                        row.name(), row.income().format(), row.expense().format(),
                        row.net().format()), 9, false)));
    }

    private static void addAccounts(VBox root,
            com.billing.report.ReportResult<AccountFlowReport> result) {
        if (result.data() == null || result.data().rows().isEmpty()) {
            return;
        }
        root.getChildren().add(label("账户可见资金流", 12, true));
        result.data().rows().stream().limit(10).forEach(row ->
                root.getChildren().add(label(String.format(
                        "%s  收入 %s  支出 %s  转入 %s  转出 %s  调整 %s  当前余额 %s",
                        row.accountName(), row.income().format(), row.expense().format(),
                        row.transferIn().format(), row.transferOut().format(),
                        row.adjustment().format(), row.currentBalance().format()), 9, false)));
        root.getChildren().add(label("注：仅统计当前身份可见交易，不能用于完整账户对账。", 9, false));
    }

    private static void addBudget(VBox root,
            com.billing.report.ReportResult<BudgetVarianceReport> result) {
        if (result.data() == null || result.data().rows().isEmpty()) {
            return;
        }
        root.getChildren().add(label("预算执行", 12, true));
        result.data().rows().stream().limit(10).forEach(row ->
                root.getChildren().add(label(String.format("%s  预算 %s  已用 %s  剩余 %s  %s",
                        row.name(), row.budget().format(), row.used().format(),
                        row.remaining().format(), row.level().label()), 9, false)));
    }

    private static Label label(String text, double size, boolean bold) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.setFont(Font.font("Microsoft YaHei UI", bold
                ? javafx.scene.text.FontWeight.BOLD : javafx.scene.text.FontWeight.NORMAL, size));
        return label;
    }

    private static String status(ReportStatus status) {
        return switch (status) {
            case READY -> "正常";
            case EMPTY -> "空数据";
            case INSUFFICIENT_DATA -> "数据不足";
            case NO_PERMISSION -> "无权限";
            case FAILED -> "失败";
        };
    }
}
