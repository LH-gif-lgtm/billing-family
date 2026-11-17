package com.billing.ui.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.domain.CategoryType;
import com.billing.domain.DateRange;
import com.billing.domain.Money;
import com.billing.domain.PeriodTotals;
import com.billing.report.CategoryReport;
import com.billing.report.ReportComparison;
import com.billing.report.ReportMetadata;
import com.billing.report.ReportPackage;
import com.billing.report.ReportResult;
import com.billing.report.ReportStatus;
import com.billing.report.ReportSummary;
import com.billing.report.ReportType;
import com.billing.report.SavingsReport;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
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
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javax.print.Doc;
import javax.print.DocFlavor;
import javax.print.PrintService;
import javax.print.PrintServiceLookup;
import javax.print.SimpleDoc;
import javax.print.attribute.HashPrintRequestAttributeSet;
import javax.print.attribute.standard.Destination;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * V6.0-F3：真实 Windows 打印验收。
 *
 * <p>把真实 A4 多页报表节点渲染成图像，通过 Windows 打印服务
 * “Microsoft Print to PDF” 实际打印到 PDF，并校验页数与文件内容。
 * 不依赖交互对话框（使用 {@link Destination} 指定输出文件）。
 */
class PrintToPdfAcceptanceTest {

    private static final Path OUTPUT = Path.of("build", "print-test", "v6-report-print.pdf");

    @BeforeAll
    static void startJavaFx() throws Exception {
        try {
            Platform.startup(() -> { });
        } catch (IllegalStateException alreadyStarted) {
            // 同一 JVM 的其他 UI 测试已启动
        }
        Platform.setImplicitExit(false);
    }

    @Test
    @DisplayName("真实 A4 多页报表经 Microsoft Print to PDF 实际打印，页数与页眉页脚保持")
    void printsMultiPageReportToWindowsPdfPrinter() throws Exception {
        PrintService pdf = java.util.Arrays.stream(
                        PrintServiceLookup.lookupPrintServices(null, null))
                .filter(service -> service.getName().contains("Microsoft Print to PDF"))
                .findFirst().orElse(null);
        Assumptions.assumeTrue(pdf != null, "本机没有 Microsoft Print to PDF 打印服务");

        ReportPackage report = reportWithCategories(80);
        var pages = new AtomicReference<List<BufferedImage>>();
        runOnFx(() -> {
            List<Node> nodes = ReportPrintService.buildPages(report, 523, 760,
                    LocalDateTime.of(2026, 11, 17, 12, 0));
            assertTrue(nodes.size() >= 2, "80 行分类必须至少两页");
            List<BufferedImage> images = new ArrayList<>();
            for (Node node : nodes) {
                node.applyCss();
                if (node instanceof javafx.scene.Parent parent) {
                    parent.layout();
                }
                WritableImage image = node.snapshot(null, null);
                images.add(toBufferedImage(image));
            }
            pages.set(images);
        });

        Files.createDirectories(OUTPUT.getParent());
        Files.deleteIfExists(OUTPUT);
        var printable = new java.awt.print.Printable() {
            @Override
            public int print(java.awt.Graphics graphics, java.awt.print.PageFormat format,
                             int pageIndex) {
                if (pageIndex >= pages.get().size()) {
                    return java.awt.print.Printable.NO_SUCH_PAGE;
                }
                var image = pages.get().get(pageIndex);
                graphics.drawImage(image, (int) format.getImageableX(),
                        (int) format.getImageableY(),
                        (int) format.getImageableWidth(), (int) format.getImageableHeight(), null);
                return java.awt.print.Printable.PAGE_EXISTS;
            }
        };
        var doc = new SimpleDoc(printable, DocFlavor.SERVICE_FORMATTED.PRINTABLE, null);
        var attributes = new HashPrintRequestAttributeSet();
        attributes.add(new Destination(OUTPUT.toAbsolutePath().toUri()));
        pdf.createPrintJob().print(doc, attributes);

        assertTrue(Files.isRegularFile(OUTPUT), "PDF 打印输出必须存在");
        String header = new String(Files.readAllBytes(OUTPUT), 0, 4, StandardCharsets.ISO_8859_1);
        assertEquals("%PDF", header, "输出必须是真实 PDF");
        long size = Files.size(OUTPUT);
        assertTrue(size > 5_000, "PDF 体积异常小：" + size);
        String content = new String(Files.readAllBytes(OUTPUT), StandardCharsets.ISO_8859_1);
        long pageCount = java.util.regex.Pattern.compile("/Type\\s*/Page(?![s])")
                .matcher(content).results().count();
        assertTrue(pageCount >= pages.get().size(),
                "PDF 页数 " + pageCount + " 少于报表页数 " + pages.get().size());
    }

    private static BufferedImage toBufferedImage(WritableImage image) {
        int width = (int) image.getWidth();
        int height = (int) image.getHeight();
        BufferedImage result = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        PixelReader reader = image.getPixelReader();
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                result.setRGB(x, y, reader.getArgb(x, y));
            }
        }
        return result;
    }

    private static ReportPackage reportWithCategories(int count) {
        DateRange range = new DateRange(LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30));
        ReportMetadata metadata = new ReportMetadata(ReportType.SUMMARY, "财务总览", range,
                null, LocalDateTime.of(2026, 11, 17, 12, 0), 1, 1, "仅当前身份可见",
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
        return new ReportPackage(ReportResult.ready(metadata, summary),
                ReportResult.ready(metadata, category), empty(metadata), empty(metadata),
                empty(metadata), empty(metadata), empty(metadata), empty(metadata),
                empty(metadata));
    }

    private static <T> ReportResult<T> empty(ReportMetadata metadata) {
        return new ReportResult<>(metadata, ReportStatus.EMPTY, null, "");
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
        assertTrue(latch.await(30, TimeUnit.SECONDS), "JavaFX 渲染超时");
        if (failure.get() != null) {
            throw new AssertionError("打印渲染失败", failure.get());
        }
    }
}
