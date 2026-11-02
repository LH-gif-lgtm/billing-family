package f1;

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
import java.time.LocalDateTime;

/**
 * F1 GUI 验收的隔离合成数据。只写传入目录下的临时数据库，绝不触碰真实 AppData。
 *
 * <p>用法：{@code java -cp "<candidate>/app/*" f1.F1Seed <candidate-root>}
 * 输出每个身份/账户/账单的 id，供 GUI 自动化核对。
 */
public final class F1Seed {

    public static final String ADMIN_PIN = "482913";
    public static final String B_PIN = "135790";
    public static final String C_PIN = "246801";
    public static final String GUEST_PIN = "112233";

    private F1Seed() {
    }

    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]).toAbsolutePath().normalize();
        Path fallback = root.resolveSibling("fallback");
        AppPaths paths = AppPaths.resolve(root, fallback);
        System.out.println("SEED_DB=" + paths.databaseFile());
        try (Database db = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION)) {
            AppServices services = AppServices.create(db, paths, AppVersion.VERSION);
            var auth = services.authenticationService();
            long adminIdentity = auth.identities().getFirst().id();
            if (services.familySecurity().credential(adminIdentity).isEmpty()) {
                auth.initializeCredential(adminIdentity, "PIN", ADMIN_PIN.toCharArray());
            }
            AccessContext admin = auth.authenticate(adminIdentity, ADMIN_PIN.toCharArray());
            services.securitySession().switchTo(admin);
            if (args.length > 1 && "empty".equals(args[1])) {
                System.out.println("SEED_ADMIN_ONLY_OK");
                return;
            }

            long bIdentity = services.familyCollaborationService().createMember(admin,
                    "验收成员B", FamilyRole.MEMBER);
            auth.initializeCredential(bIdentity, "PIN", B_PIN.toCharArray());
            long cIdentity = services.familyCollaborationService().createMember(admin,
                    "验收成员C", FamilyRole.MEMBER);
            auth.initializeCredential(cIdentity, "PIN", C_PIN.toCharArray());
            long dIdentity = services.familyCollaborationService().createMember(admin,
                    "验收访客D", FamilyRole.GUEST);
            auth.initializeCredential(dIdentity, "PIN", GUEST_PIN.toCharArray());

            var finance = services.familyFinanceService();
            long salary = services.categoryService()
                    .resolveByName("工资", CategoryType.INCOME).orElseThrow().id();
            long food = services.categoryService()
                    .resolveByName("买菜", CategoryType.EXPENSE).orElseThrow().id();
            long rent = services.categoryService()
                    .resolveByName("房租", CategoryType.EXPENSE).orElseThrow().id();
            long traffic = services.categoryService()
                    .resolveByName("交通", CategoryType.EXPENSE).orElseThrow().id();

            long familyBank = finance.createAccount(admin, new AccountService.CreateCommand(
                    "家庭银行卡", AccountType.BANK_CARD, Money.parse("20000.00"), "F1 合成"),
                    DataVisibility.FAMILY);
            long familyCash = finance.createAccount(admin, new AccountService.CreateCommand(
                    "家庭现金", AccountType.CASH, Money.parse("1000.00"), "F1 合成"),
                    DataVisibility.FAMILY);
            long adminPrivate = finance.createAccount(admin, new AccountService.CreateCommand(
                    "管理员私房钱", AccountType.CASH, Money.parse("500.00"), "F1 合成"),
                    DataVisibility.PRIVATE);

            finance.createTransaction(admin, TransactionCommand.income(Money.parse("12000.00"),
                    familyBank, salary, LocalDate.now().atTime(9, 0))
                    .withRemark("F1 家庭工资").confirmedByUser(), DataVisibility.FAMILY);
            long lunch = save(services, admin, TransactionCommand.expense(Money.parse("99.00"),
                    familyCash, food, LocalDate.now().atTime(12, 0))
                    .withRemark("F1 GUI午餐").confirmedByUser(), DataVisibility.FAMILY);
            finance.createTransaction(admin, TransactionCommand.expense(Money.parse("77.00"),
                    adminPrivate, traffic, LocalDate.now().atTime(7, 30))
                    .withRemark("F1 管理员私人交通").confirmedByUser(), DataVisibility.PRIVATE);
            long voided = save(services, admin, TransactionCommand.expense(Money.parse("15.00"),
                    familyCash, food, LocalDate.now().minusDays(1).atTime(18, 0))
                    .withRemark("F1 将作废").confirmedByUser(), DataVisibility.FAMILY);
            finance.voidTransaction(admin, voided, "F1 合成已作废账单");

            long rule = finance.createRecurringRule(admin, "F1 固定房租", TxnType.EXPENSE,
                    Money.parse("2000.00"), familyBank, rent, RecurrenceFrequency.MONTHLY, 1,
                    LocalDate.now().withDayOfMonth(1), null, "F1 合成", DataVisibility.FAMILY);
            finance.generateDueRecurring(admin, LocalDate.now());
            var pending = finance.pendingRecurringRows(admin).stream()
                    .filter(row -> row.rule().id() == rule).findFirst().orElseThrow();
            finance.confirmRecurring(admin, pending.occurrence().id(), new TransactionCommand(
                    TxnType.EXPENSE, pending.occurrence().amount(), familyBank, null, rent,
                    admin.memberId(), pending.occurrence().dueDate().atTime(8, 0),
                    "F1 固定房租已确认", null, true));

            long pendingRule = finance.createRecurringRule(admin, "F1 待确认水费", TxnType.EXPENSE,
                    Money.parse("88.00"), familyBank, rent, RecurrenceFrequency.MONTHLY, 2,
                    LocalDate.now().withDayOfMonth(2), null, "F1 合成", DataVisibility.FAMILY);
            finance.generateDueRecurring(admin, LocalDate.now());
            long pendingOccurrence = finance.pendingRecurringRows(admin).stream()
                    .filter(row -> row.rule().id() == pendingRule).findFirst().orElseThrow()
                    .occurrence().id();

            finance.saveBudget(admin, BudgetPeriod.MONTH, BudgetPeriod.MONTH.keyOf(LocalDate.now()),
                    null, Money.parse("5000.00"), 80, 100, 120, "F1 合成预算",
                    DataVisibility.FAMILY);

            AccessContext b = auth.authenticate(bIdentity, B_PIN.toCharArray());
            services.securitySession().switchTo(b);
            long bPrivate = finance.createAccount(b, new AccountService.CreateCommand(
                    "B的私房钱", AccountType.CASH, Money.parse("300.00"), "F1 合成"),
                    DataVisibility.PRIVATE);
            long bTxn = save(services, b, TransactionCommand.expense(Money.parse("33.00"),
                    bPrivate, food, LocalDate.now().atTime(15, 0))
                    .withRemark("B的私人午餐").confirmedByUser(), DataVisibility.PRIVATE);

            AccessContext c = auth.authenticate(cIdentity, C_PIN.toCharArray());
            services.securitySession().switchTo(c);
            long cPrivate = finance.createAccount(c, new AccountService.CreateCommand(
                    "C的私房钱", AccountType.CASH, Money.parse("200.00"), "F1 合成"),
                    DataVisibility.PRIVATE);
            save(services, c, TransactionCommand.expense(Money.parse("44.00"),
                    cPrivate, food, LocalDate.now().atTime(16, 0))
                    .withRemark("C的私人午餐").confirmedByUser(), DataVisibility.PRIVATE);

            services.securitySession().switchTo(admin);
            System.out.println("ADMIN_IDENTITY=" + adminIdentity + " MEMBER_ID=" + admin.memberId());
            System.out.println("B_IDENTITY=" + bIdentity + " C_IDENTITY=" + cIdentity
                    + " D_IDENTITY=" + dIdentity);
            System.out.println("FAMILY_BANK=" + familyBank + " FAMILY_CASH=" + familyCash
                    + " ADMIN_PRIVATE=" + adminPrivate);
            System.out.println("B_PRIVATE=" + bPrivate + " B_TXN=" + bTxn
                    + " C_PRIVATE=" + cPrivate);
            System.out.println("LUNCH_TXN=" + lunch + " VOIDED_TXN=" + voided);
            System.out.println("FIXED_RULE=" + rule + " PENDING_RULE=" + pendingRule
                    + " PENDING_OCCURRENCE=" + pendingOccurrence);
            System.out.println("SEED_OK");
        }
    }

    private static long save(AppServices services, AccessContext actor,
            TransactionCommand command, DataVisibility visibility) {
        return services.familyFinanceService().createTransaction(actor, command, visibility).txnId();
    }
}
