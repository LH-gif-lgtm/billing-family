import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.domain.AccountType;
import com.billing.domain.BudgetPeriod;
import com.billing.domain.CategoryType;
import com.billing.domain.DataVisibility;
import com.billing.domain.FamilyRole;
import com.billing.domain.Money;
import com.billing.domain.RecurrenceFrequency;
import com.billing.domain.TxnType;
import com.billing.security.AccessContext;
import com.billing.service.AccountService;
import com.billing.service.TransactionCommand;
import java.nio.file.Path;
import java.time.LocalDate;

/** 用 Phase 4 代码创建一份带完整 resource_access 的合成旧账本。 */
public final class Phase4Seed {
    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]).toAbsolutePath().normalize();
        AppPaths paths = AppPaths.resolve(root, root.resolveSibling("fallback"));
        try (Database db = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION)) {
            AppServices services = AppServices.create(db, paths, AppVersion.VERSION);
            var auth = services.authenticationService();
            long adminId = auth.identities().getFirst().id();
            if (services.familySecurity().credential(adminId).isEmpty()) {
                auth.initializeCredential(adminId, "PIN", "482913".toCharArray());
            }
            AccessContext admin = auth.authenticate(adminId, "482913".toCharArray());
            services.securitySession().switchTo(admin);

            long bId = services.familyCollaborationService().createMember(admin, "P4成员B", FamilyRole.MEMBER);
            auth.initializeCredential(bId, "PIN", "135790".toCharArray());
            AccessContext b = auth.authenticate(bId, "135790".toCharArray());

            var finance = services.familyFinanceService();
            long salary = services.categoryService().resolveByName("工资", CategoryType.INCOME).orElseThrow().id();
            long food = services.categoryService().resolveByName("买菜", CategoryType.EXPENSE).orElseThrow().id();
            long cash = services.accounts().findByName("现金").orElseThrow().id();
            long family = finance.createAccount(admin, new AccountService.CreateCommand(
                    "P4家庭卡", AccountType.BANK_CARD, Money.parse("10000.00"), "P4合成"), DataVisibility.FAMILY);
            long adminPrivate = finance.createAccount(admin, new AccountService.CreateCommand(
                    "P4管理员私房钱", AccountType.CASH, Money.parse("500.00"), "P4合成"), DataVisibility.PRIVATE);

            finance.createTransaction(admin, TransactionCommand.income(Money.parse("12000.00"), family,
                    salary, LocalDate.now().atTime(9, 0)).withRemark("P4工资").confirmedByUser(),
                    DataVisibility.FAMILY);
            finance.createTransaction(admin, TransactionCommand.expense(Money.parse("150.00"), cash, food,
                    LocalDate.now().atTime(12, 0)).withRemark("P4午餐").confirmedByUser(),
                    DataVisibility.FAMILY);
            finance.createTransaction(admin, TransactionCommand.expense(Money.parse("77.00"), adminPrivate, food,
                    LocalDate.now().atTime(7, 0)).withRemark("P4管理员私人").confirmedByUser(),
                    DataVisibility.PRIVATE);

            services.securitySession().switchTo(b);
            long bPrivate = finance.createAccount(b, new AccountService.CreateCommand(
                    "P4成员B私房钱", AccountType.CASH, Money.parse("300.00"), "P4合成"), DataVisibility.PRIVATE);
            long bTxn = finance.createTransaction(b, TransactionCommand.expense(Money.parse("33.00"), bPrivate, food,
                    LocalDate.now().atTime(15, 0)).withRemark("P4成员B私人").confirmedByUser(),
                    DataVisibility.PRIVATE).txnId();
            services.securitySession().switchTo(admin);

            finance.saveBudget(admin, BudgetPeriod.MONTH, BudgetPeriod.MONTH.keyOf(LocalDate.now()),
                    null, Money.parse("5000.00"), 80, 100, 120, "P4预算", DataVisibility.FAMILY);
            finance.createRecurringRule(admin, "P4固定房租", TxnType.EXPENSE, Money.parse("2000.00"),
                    family, services.categoryService().resolveByName("房租", CategoryType.EXPENSE).orElseThrow().id(),
                    RecurrenceFrequency.MONTHLY, 1, LocalDate.now().withDayOfMonth(1), null, "P4合成",
                    DataVisibility.FAMILY);

            boolean adminSeesB = false;
            try { services.authorizedFinanceQueries().transactionDetail(admin, bTxn); adminSeesB = true; }
            catch (RuntimeException ignored) { }
            System.out.println("PHASE4_SEED_OK admin=" + adminId + " b=" + bId + " family=" + family
                    + " adminPrivate=" + adminPrivate + " bPrivate=" + bPrivate + " bTxn=" + bTxn
                    + " adminSeesB=" + adminSeesB);
        }
    }
}
