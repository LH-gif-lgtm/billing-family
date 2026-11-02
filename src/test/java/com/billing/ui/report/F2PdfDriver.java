package com.billing.ui.report;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.report.ComparisonMode;
import com.billing.report.ReportPackage;
import com.billing.report.ReportPeriod;
import com.billing.security.AccessContext;
import com.billing.ui.viewmodel.ReportCenterViewModel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.print.PageLayout;
import javafx.print.Printer;
import javafx.print.PrinterJob;
import javafx.scene.Node;

/**
 * F2 system-print verification driver. Runs the candidate JAR and prints the
 * real report nodes through the installed Microsoft Print to PDF driver.
 *
 * <p>This is an acceptance tool, not production code. The save dialog is a
 * native Windows dialog, so a small AWT watcher pastes the requested PDF path.
 */
public final class F2PdfDriver {

    private F2PdfDriver() {
    }

    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]).toAbsolutePath().normalize();
        Path pdf = Path.of(args[1]).toAbsolutePath().normalize();
        boolean multi = args.length < 3 || !"single".equals(args[2]);
        boolean countOnly = args.length > 2 && "count".equals(args[2]);
        Files.createDirectories(pdf.getParent());
        Files.deleteIfExists(pdf);

        AppPaths paths = AppPaths.resolve(root, root.resolve("_f2_fallback"));
        Database database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        AppServices services = AppServices.create(database, paths, AppVersion.VERSION);
        try {
            long identity = services.authenticationService().identities().getFirst().id();
            AccessContext admin = services.authenticationService().authenticate(identity,
                    "482913".toCharArray());
            services.securitySession().switchTo(admin);
            ReportPackage report = new ReportCenterViewModel(services.reportQueryService())
                    .load(admin, ReportPeriod.THIS_MONTH, null,
                            ComparisonMode.PREVIOUS_PERIOD, 10);

            Printer printer = Printer.getAllPrinters().stream()
                    .filter(candidate -> candidate.getName().toLowerCase()
                            .contains("microsoft print to pdf"))
                    .findFirst().orElseThrow(() -> new IllegalStateException(
                            "Microsoft Print to PDF not installed"));
            Platform.startup(() -> { });
            Platform.setImplicitExit(false);
            if (countOnly) {
                runOnFx(() -> countReport(report, printer));
            } else {
                runOnFx(() -> printReport(report, printer, pdf, multi));
            }
        } finally {
            database.close();
            Platform.exit();
        }
    }

    private static void countReport(ReportPackage report, Printer printer) {
        PrinterJob job = PrinterJob.createPrinterJob(printer);
        if (job == null) {
            throw new IllegalStateException("cannot create printer job");
        }
        PageLayout layout = job.getJobSettings().getPageLayout();
        List<Node> pages = ReportPrintService.buildPages(report,
                layout.getPrintableWidth(), layout.getPrintableHeight(), LocalDateTime.now());
        System.out.printf("F2_COUNT printer=%s pages=%d layout=%.0fx%.0f%n",
                printer.getName(), pages.size(),
                layout.getPrintableWidth(), layout.getPrintableHeight());
    }

    private static void printReport(ReportPackage report, Printer printer, Path pdf, boolean multi)
            throws Exception {
        PrinterJob job = PrinterJob.createPrinterJob(printer);
        if (job == null) {
            throw new IllegalStateException("cannot create printer job");
        }
        PageLayout layout = job.getJobSettings().getPageLayout();
        ReportPrintService.PrintTab tab = multi
                ? ReportPrintService.PrintTab.FULL : ReportPrintService.PrintTab.OVERVIEW;
        List<Node> pages = ReportPrintService.buildPages(report,
                layout.getPrintableWidth(), layout.getPrintableHeight(), LocalDateTime.now(), tab);
        List<Node> selected = pages;
        job.getJobSettings().setJobName("Billing-F2-" + (multi ? "multi" : "single"));
        System.out.printf("F2 printer=%s scope=%s pages=%d selected=%d layout=%.0fx%.0f%n",
                printer.getName(), tab, pages.size(), selected.size(),
                layout.getPrintableWidth(), layout.getPrintableHeight());
        startSaveDialogWatcher(pdf);
        for (Node page : selected) {
            if (!job.printPage(layout, page)) {
                throw new IllegalStateException("printPage returned false");
            }
        }
        System.out.println("F2 printJobEnded=" + job.endJob());
        long deadline = System.currentTimeMillis() + 90_000;
        while ((!Files.isRegularFile(pdf) || Files.size(pdf) == 0)
                && System.currentTimeMillis() < deadline) {
            Thread.sleep(200);
        }
        if (!Files.isRegularFile(pdf) || Files.size(pdf) == 0) {
            throw new IllegalStateException("PDF was not produced: " + pdf);
        }
        System.out.println("F2 pdf=" + pdf + " bytes=" + Files.size(pdf));
    }

    private static void runOnFx(ThrowingRunnable action) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.runLater(() -> {
            try {
                action.run();
            } catch (Throwable error) {
                failure.set(error);
            } finally {
                done.countDown();
            }
        });
        if (!done.await(120, TimeUnit.SECONDS)) {
            throw new IllegalStateException("FX print timeout");
        }
        if (failure.get() != null) {
            throw new IllegalStateException("FX print failed", failure.get());
        }
    }

    private static void startSaveDialogWatcher(Path pdf) {
        Thread watcher = new Thread(() -> {
            try {
                Thread.sleep(2200);
                java.awt.Robot robot = new java.awt.Robot();
                robot.setAutoDelay(80);
                java.awt.datatransfer.StringSelection selection =
                        new java.awt.datatransfer.StringSelection(pdf.toString());
                java.awt.Toolkit.getDefaultToolkit().getSystemClipboard()
                        .setContents(selection, null);
                robot.keyPress(java.awt.event.KeyEvent.VK_CONTROL);
                robot.keyPress(java.awt.event.KeyEvent.VK_A);
                robot.keyRelease(java.awt.event.KeyEvent.VK_A);
                robot.keyRelease(java.awt.event.KeyEvent.VK_CONTROL);
                robot.keyPress(java.awt.event.KeyEvent.VK_CONTROL);
                robot.keyPress(java.awt.event.KeyEvent.VK_V);
                robot.keyRelease(java.awt.event.KeyEvent.VK_V);
                robot.keyRelease(java.awt.event.KeyEvent.VK_CONTROL);
                Thread.sleep(500);
                robot.keyPress(java.awt.event.KeyEvent.VK_ENTER);
                robot.keyRelease(java.awt.event.KeyEvent.VK_ENTER);
            } catch (Exception ignored) {
                // The print driver may use a different dialog; the caller still
                // fails honestly if no PDF appears.
            }
        }, "f2-save-dialog-watcher");
        watcher.setDaemon(true);
        watcher.start();
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }
}
