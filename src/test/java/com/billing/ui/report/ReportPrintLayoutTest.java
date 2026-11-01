package com.billing.ui.report;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.domain.CategoryType;
import com.billing.domain.DateRange;
import com.billing.domain.Money;
import com.billing.domain.PeriodTotals;
import com.billing.report.CategoryReport;
import com.billing.report.ComparisonMode;
import com.billing.report.ReportComparison;
import com.billing.report.ReportMetadata;
import com.billing.report.ReportPackage;
import com.billing.report.ReportResult;
import com.billing.report.ReportStatus;
import com.billing.report.ReportSummary;
import com.billing.report.ReportType;
import com.billing.report.SavingsReport;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Label;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** H3：真实 JavaFX 节点上的多页渲染、页眉/页脚与重复表头。 */
class ReportPrintLayoutTest {

    @BeforeAll
    static void startJavaFx() throws Exception {
        try {
            Platform.startup(() -> { });
        } catch (IllegalStateException alreadyStarted) {
            // 同一 JVM 的其他 UI 测试已经启动 JavaFX。
        }
        Platform.setImplicitExit(false);
    }

    @Test
    @DisplayName("H3-03：80 行分类报表生成多页，每页有标题/页码/续页表头")
    void rendersMultipleA4PagesWithRepeatedHeaders() throws Exception {
        ReportPackage report = reportWithCategories(80);
        AtomicReference<List<Node>> pages = new AtomicReference<>();
        runOnFx(() -> pages.set(ReportPrintService.buildPages(report, 523, 760,
                LocalDateTime.of(2026, 11, 1, 12, 0))));

        assertTrue(pages.get().size() >= 2, "80 行分类必须分成多页");
        int total = pages.get().size();
        for (int index = 0; index < total; index++) {
            String text = labels(pages.get().get(index));
            assertTrue(text.contains("Billing 专业财务报表"), "每页必须有页眉标题");
            assertTrue(text.contains("第 " + (index + 1) + " / " + total + " 页"),
                    "每页必须有页码与总页数");
            assertTrue(text.contains("支出分类"), "每页必须重复所属表格标题");
            assertTrue(text.contains("分类") && text.contains("金额"),
                    "跨页表格必须重复列标题");
        }
        String second = labels(pages.get().get(1));
        assertTrue(second.contains("（续）"), "续页必须标记表格续接");
    }

    private static ReportPackage reportWithCategories(int count) {
        DateRange range = new DateRange(LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30));
        ReportMetadata metadata = new ReportMetadata(ReportType.SUMMARY, "财务总览", range,
                null, LocalDateTime.of(2026, 11, 1, 12, 0), 1, 1, "仅当前身份可见",
                "正常账单，金额按分计算");
        PeriodTotals totals = new PeriodTotals(Money.parse("1000.00"), Money.parse("800.00"),
                1, count);
        ReportSummary summary = new ReportSummary(totals, Money.parse("1000.00"),
                Money.parse("10.00"), ReportComparison.none(totals),
                new SavingsReport(totals.income(), totals.expense(), totals.net(), 2000,
                        true, "储蓄率"));
        List<CategoryReport.Row> rows = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            rows.add(new CategoryReport.Row(index + 1, "分类 " + (index + 1),
                    Money.parse("10.00"), 1, 125, Money.ZERO, OptionalInt.empty()));
        }
        CategoryReport category = new CategoryReport(CategoryType.EXPENSE,
                Money.parse("800.00"), rows, false);
        ReportResult<ReportSummary> summaryResult = ReportResult.ready(metadata, summary);
        ReportResult<CategoryReport> expense = ReportResult.ready(metadata, category);
        return new ReportPackage(summaryResult, expense, empty(metadata), empty(metadata),
                empty(metadata), empty(metadata), empty(metadata), empty(metadata),
                empty(metadata));
    }

    private static <T> ReportResult<T> empty(ReportMetadata metadata) {
        return new ReportResult<>(metadata, ReportStatus.EMPTY, null, "");
    }

    private static String labels(Node node) {
        StringBuilder text = new StringBuilder();
        for (Node child : node.lookupAll(".label")) {
            if (child instanceof Label label && label.getText() != null) {
                text.append(label.getText()).append('\n');
            }
        }
        return text.toString();
    }

    private static void runOnFx(Runnable action) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.runLater(() -> {
            try {
                action.run();
            } catch (Throwable error) {
                failure.set(error);
            } finally {
                latch.countDown();
            }
        });
        assertTrue(latch.await(15, TimeUnit.SECONDS), "JavaFX 操作超时");
        if (failure.get() != null) {
            throw new AssertionError("JavaFX 渲染失败", failure.get());
        }
    }
}
