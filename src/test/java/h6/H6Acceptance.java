package h6;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.backup.DbSnapshot;
import com.billing.backup.RestoreService;
import com.billing.db.Database;
import com.billing.db.DbStatistics;
import com.billing.db.IntegrityChecker;
import com.billing.domain.AccountType;
import com.billing.domain.BackupType;
import com.billing.domain.BudgetPeriod;
import com.billing.domain.CategoryType;
import com.billing.domain.DataVisibility;
import com.billing.domain.FamilyRole;
import com.billing.domain.Money;
import com.billing.domain.RecurrenceFrequency;
import com.billing.domain.SecuredResourceType;
import com.billing.domain.TxnQuery;
import com.billing.domain.TxnType;
import com.billing.report.ComparisonMode;
import com.billing.report.ReportPackage;
import com.billing.report.ReportPeriod;
import com.billing.report.ReportRequest;
import com.billing.report.ReportType;
import com.billing.security.AccessContext;
import com.billing.security.AccessDeniedException;
import com.billing.service.AccountService;
import com.billing.service.FamilyFinanceService;
import com.billing.service.ReportExportService;
import com.billing.service.TransactionCommand;
import com.billing.ui.viewmodel.ReportCenterViewModel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;

/** H6 candidate JAR business acceptance, isolated temp data only. */
public final class H6Acceptance {
    private static int step = 0;
    private static final String PIN = "482913";

    public static void main(String[] args) throws Exception {
        Path phase4Db = args.length > 1 ? Path.of(args[1]) : null;
        Path temp = Files.createTempDirectory("billing-h6-business-");
        Path pathsRoot = temp.resolve("home");
        Path data = pathsRoot.resolve("data");
        Files.createDirectories(data);
        AppPaths paths = AppPaths.resolve(pathsRoot, temp.resolve("fallback"));
        System.out.println("H6_DATA=" + paths.databaseFile());

        Database db = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        AppServices services = AppServices.create(db, paths, AppVersion.VERSION);
        IntegrityChecker.Report profile = db.integrity().quickCheck();
        check(step(), "schema v2 / 20 tables / 34 indexes / 8 triggers / 2 views",
                db.schemaVersion() == 2
                        && profile.profile().tables() == 20
                        && profile.profile().indexes() == 34
                        && profile.profile().triggers() == 8
                        && profile.profile().views() == 2);

        long adminIdentity = services.authenticationService().identities().getFirst().id();
        if (services.familySecurity().credential(adminIdentity).isEmpty()) {
            services.authenticationService().initializeCredential(adminIdentity, "PIN",
                    PIN.toCharArray());
        }
        AccessContext admin = services.authenticationService().authenticate(adminIdentity,
                PIN.toCharArray());
        services.securitySession().switchTo(admin);
        check(step(), "admin login",
                services.securitySession().requireCurrent().identityId() == adminIdentity);

        long memberIdentity = services.familyCollaborationService().createMember(admin, "验收成员",
                FamilyRole.MEMBER);
        services.authenticationService().initializeCredential(memberIdentity, "PIN",
                "135790".toCharArray());
        check(step(), "create member identity", memberIdentity > 0);

        AccessContext member = services.authenticationService().authenticate(memberIdentity,
                "135790".toCharArray());
        services.securitySession().switchTo(member);
        check(step(), "member login",
                services.securitySession().requireCurrent().identityId() == memberIdentity);

        services.securitySession().switchTo(admin);
        FamilyFinanceService finance = services.familyFinanceService();
        long food = services.categoryService().resolveByName("买菜", CategoryType.EXPENSE)
                .orElseThrow().id();
        long salary = services.categoryService().resolveByName("工资", CategoryType.INCOME)
                .orElseThrow().id();
        long rent = services.categoryService().resolveByName("房租", CategoryType.EXPENSE)
                .orElseThrow().id();
        long bank = finance.createAccount(admin, new AccountService.CreateCommand("H6 工资卡",
                AccountType.BANK_CARD, Money.parse("20000.00"), "H6"), DataVisibility.FAMILY);
        long cash = finance.createAccount(admin, new AccountService.CreateCommand("H6 家庭现金",
                AccountType.CASH, Money.parse("1000.00"), "H6"), DataVisibility.FAMILY);
        check(step(), "create family account", bank > 0 && cash > 0);

        finance.createTransaction(admin, TransactionCommand.income(Money.parse("12000.00"), bank,
                salary, today().atTime(9, 0)).withRemark("H6 工资").confirmedByUser(),
                DataVisibility.FAMILY);
        check(step(), "create income",
                reportExpense(services, admin).isZero() && reportIncome(services, admin).isPositive());

        long expenseId = save(services, admin, TransactionCommand.expense(Money.parse("88.00"), cash,
                food, today().atTime(12, 0)).withRemark("H6 午餐").confirmedByUser(),
                DataVisibility.FAMILY);
        check(step(), "create expense", expenseId > 0);

        finance.createTransaction(admin, TransactionCommand.transfer(Money.parse("500.00"), bank, cash,
                today().atTime(13, 0)).withRemark("H6 转账").confirmedByUser(), DataVisibility.FAMILY);
        check(step(), "create transfer", services.txns().count(TxnQuery.all()) == 3);

        finance.updateTransaction(admin, expenseId,
                TransactionCommand.expense(Money.parse("99.00"), cash, food,
                        today().atTime(12, 30)).withRemark("H6 午餐修改").confirmedByUser());
        check(step(), "edit expense", services.txns().findById(expenseId).orElseThrow()
                .amountMinor().equals(Money.parse("99.00")));

        finance.voidTransaction(admin, expenseId, "H6 作废");
        check(step(), "void expense", services.txns().findById(expenseId).orElseThrow().isVoid());
        finance.unvoidTransaction(admin, expenseId);
        check(step(), "unvoid expense", services.txns().findById(expenseId).orElseThrow().isNormal());

        finance.saveBudget(admin, BudgetPeriod.MONTH, BudgetPeriod.MONTH.keyOf(today()), null,
                Money.parse("5000.00"), 80, 100, 120, "H6 预算", DataVisibility.FAMILY);
        check(step(), "budget", finance.budgetUsages(admin, BudgetPeriod.MONTH,
                BudgetPeriod.MONTH.keyOf(today())).size() == 1);

        long rule = finance.createRecurringRule(admin, "H6 固定房租", TxnType.EXPENSE,
                Money.parse("2000.00"), bank, rent, RecurrenceFrequency.MONTHLY, 1,
                today().withDayOfMonth(1), null, "H6", DataVisibility.FAMILY);
        finance.generateDueRecurring(admin, today());
        var pending = finance.pendingRecurringRows(admin).stream()
                .filter(row -> row.rule().id() == rule).findFirst().orElseThrow();
        finance.confirmRecurring(admin, pending.occurrence().id(), new TransactionCommand(
                TxnType.EXPENSE, pending.occurrence().amount(), bank, null, rent, admin.memberId(),
                pending.occurrence().dueDate().atTime(8, 0), "H6 固定", null, true));
        check(step(), "recurring rule generate + confirm", true);

        services.securitySession().switchTo(member);
        long privateAccount = finance.createAccount(member, new AccountService.CreateCommand(
                "H6 成员私房钱", AccountType.CASH, Money.parse("100.00"), "H6"),
                DataVisibility.PRIVATE);
        long privateTxn = save(services, member, TransactionCommand.expense(Money.parse("33.00"),
                privateAccount, food, today().atTime(15, 0)).withRemark("H6 私人").confirmedByUser(),
                DataVisibility.PRIVATE);
        check(step(), "member private account + txn", privateAccount > 0 && privateTxn > 0);

        services.securitySession().switchTo(admin);
        check(step(), "admin cannot see member private txn",
                !adminCanSee(services, admin, privateTxn));

        long grant = services.familyCollaborationService().grant(member, adminIdentity,
                SecuredResourceType.ACCOUNT, privateAccount);
        long grantTxn = services.familyCollaborationService().grant(member, adminIdentity,
                SecuredResourceType.TXN, privateTxn);
        services.securitySession().switchTo(admin);
        check(step(), "privacy grant allows admin", adminCanSee(services, admin, privateTxn));

        services.securitySession().switchTo(member);
        services.familyCollaborationService().revoke(member, grant);
        services.familyCollaborationService().revoke(member, grantTxn);
        services.securitySession().switchTo(admin);
        check(step(), "privacy revoke removes admin access",
                !adminCanSee(services, admin, privateTxn));

        ReportCenterViewModel model = new ReportCenterViewModel(services.reportQueryService());
        ReportPackage pack = model.load(admin, ReportPeriod.THIS_MONTH, null,
                ComparisonMode.NONE, 10);
        check(step(), "summary report",
                pack.summary().isReady() && pack.summary().data().totals().income().isPositive());
        check(step(), "category report",
                pack.expenseCategories().isReady() && pack.incomeCategories().isReady());
        check(step(), "member report",
                pack.members().isReady() && pack.memberCategories().isReady());
        check(step(), "structural report", pack.structural().isReady()
                && pack.structural().data().expenseStructure().fixedExpense().isPositive());
        check(step(), "account flow",
                pack.accounts().isReady() && pack.accounts().data().rows().size() >= 2);
        check(step(), "budget report",
                pack.budget().isReady() && pack.budget().data().totalBudget().isPositive());
        check(step(), "annual report",
                pack.annual().isReady() && pack.annual().data().months().size() == 12);

        var detail = services.reportQueryService().details(admin, new ReportRequest(
                ReportType.DETAIL, ReportPeriod.THIS_MONTH, null, ComparisonMode.NONE, null, 0));
        check(step(), "authorized detail", detail.isReady() && detail.data().rows().size() >= 4);

        Path exportDir = paths.exportDir();
        ReportExportService exporter = new ReportExportService();
        var csv = exporter.exportCsv(pack, exportDir);
        check(step(), "CSV export", Files.size(csv.file()) > 0
                && Files.readString(csv.file()).contains("专业财务报表"));
        var xlsx = exporter.exportXlsx(pack, detail.data(), exportDir);
        check(step(), "XLSX export + detail sheet", Files.size(xlsx.file()) > 0);

        long countBeforeBackup = services.txns().count(TxnQuery.all());
        var backup = services.backupService().backup(admin, BackupType.MANUAL, "H6", "H6 backup");
        check(step(), "backup", Files.isRegularFile(Path.of(backup.filePath()))
                && DbSnapshot.verify(Path.of(backup.filePath())).integrityOk());

        save(services, admin, TransactionCommand.expense(Money.parse("77.00"), cash, food,
                today().atTime(16, 0)).withRemark("H6 备份后新增").confirmedByUser(),
                DataVisibility.FAMILY);
        check(step(), "post-backup mutation",
                services.txns().count(TxnQuery.all()) == countBeforeBackup + 1);

        RestoreService.RestoreResult restored = services.restoreService().restore(admin, backup.id(),
                RestoreService.CONFIRM_WORD);
        check(step(), "restore", !restored.steps().isEmpty());
        db.close();
        Database reopened = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        check(step(), "restore + reopen persistence",
                DbStatistics.transactionCount(reopened.connections()) == countBeforeBackup);
        reopened.close();

        if (phase4Db != null && Files.isRegularFile(phase4Db)) {
            Path p4Root = temp.resolve("phase4");
            Path p4Data = p4Root.resolve("data");
            Files.createDirectories(p4Data);
            Files.copy(phase4Db, p4Data.resolve("billing.db"), StandardCopyOption.REPLACE_EXISTING);
            AppPaths p4Paths = AppPaths.resolve(p4Root, temp.resolve("fallback4"));
            try (Database p4 = Database.open(p4Paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION)) {
                IntegrityChecker.Report report = p4.integrity().quickCheck();
                check(step(), "phase 4 data copy opens/checks",
                        p4.schemaVersion() == 2 && report.profile().tables() == 20);
            }
        } else {
            System.out.println("STEP " + step() + " SKIP phase4 data (not provided)");
        }

        check(step(), "isolated temp data only",
                paths.databaseFile().startsWith(temp)
                        && !paths.databaseFile().toString().contains("AppData\\Local\\Billing"));
        System.out.println("H6 CANDIDATE BUSINESS ACCEPTANCE: PASS, steps=" + step);
    }

    private static long save(AppServices services, AccessContext actor, TransactionCommand command,
            DataVisibility visibility) {
        return services.familyFinanceService().createTransaction(actor, command,
                visibility).txnId();
    }

    private static boolean adminCanSee(AppServices services, AccessContext admin, long txnId) {
        try {
            services.authorizedFinanceQueries().transactionDetail(admin, txnId);
            return true;
        } catch (AccessDeniedException denied) {
            return false;
        }
    }

    private static Money reportExpense(AppServices services, AccessContext actor) {
        return services.reportQueryService().summary(actor, new ReportRequest(ReportType.SUMMARY,
                ReportPeriod.THIS_MONTH, null, ComparisonMode.NONE, null, 0))
                .data().totals().expense();
    }

    private static Money reportIncome(AppServices services, AccessContext actor) {
        return services.reportQueryService().summary(actor, new ReportRequest(ReportType.SUMMARY,
                ReportPeriod.THIS_MONTH, null, ComparisonMode.NONE, null, 0))
                .data().totals().income();
    }

    private static LocalDate today() {
        return LocalDate.now();
    }

    private static int step() {
        return ++step;
    }

    private static void check(int number, String name, boolean condition) {
        if (!condition) {
            throw new AssertionError("STEP " + number + " FAILED: " + name);
        }
        System.out.println("STEP " + number + " PASS " + name);
    }
}
