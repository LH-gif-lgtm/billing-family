package com.billing.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.domain.AccountType;
import com.billing.domain.BudgetPeriod;
import com.billing.domain.CategoryType;
import com.billing.domain.DataVisibility;
import com.billing.domain.DateRange;
import com.billing.domain.FamilyRole;
import com.billing.domain.Money;
import com.billing.domain.RecurrenceFrequency;
import com.billing.domain.TxnQuery;
import com.billing.service.AccountService;
import com.billing.service.ExportService;
import com.billing.service.TransactionCommand;
import com.billing.support.TempDb;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FamilyFinanceAuthorizationTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-11T12:00:00Z"),
            ZoneId.of("Asia/Shanghai"));
    @TempDir Path temp;

    @Test
    void accountBalancesBudgetsAndGoalsAreScopedAtSqlBoundary() {
        try (Fixture fixture = fixture()) {
            long privateAccount = fixture.services.familyFinanceService().createAccount(fixture.member,
                    new AccountService.CreateCommand("成员私房钱", AccountType.CASH,
                            Money.parse("500"), null), DataVisibility.PRIVATE);
            fixture.services.familyFinanceService().saveBudget(fixture.member, BudgetPeriod.MONTH,
                    "2026-10", null, Money.parse("1000"), 80, 100, 120, null,
                    DataVisibility.PRIVATE);
            fixture.services.familyFinanceService().createSavingsGoal(fixture.member, "个人旅行",
                    Money.parse("3000"), Money.parse("500"), LocalDate.of(2027, 5, 1),
                    DataVisibility.PRIVATE);

            assertFalse(fixture.services.familyFinanceService().accounts(fixture.admin, false).stream()
                    .anyMatch(account -> account.id() == privateAccount));
            assertEquals(Money.ZERO, fixture.services.familyFinanceService().visibleAssets(fixture.admin));
            assertTrue(fixture.services.familyFinanceService().budgets(fixture.admin,
                    BudgetPeriod.MONTH, "2026-10").isEmpty());
            assertTrue(fixture.services.familyFinanceService().savingsGoals(fixture.admin).isEmpty());
            assertEquals(Money.parse("500"),
                    fixture.services.familyFinanceService().visibleAssets(fixture.member));
        }
    }

    @Test
    void statisticsCsvAndXlsxNeverContainPrivateTransaction() throws Exception {
        try (Fixture fixture = fixture()) {
            long account = fixture.services.familyFinanceService().createAccount(fixture.member,
                    new AccountService.CreateCommand("隐私账户", AccountType.CASH, Money.ZERO, null),
                    DataVisibility.PRIVATE);
            long category = fixture.services.categories().findAll().stream()
                    .filter(item -> item.type() == CategoryType.INCOME && item.level() == 2)
                    .findFirst().orElseThrow().id();
            TransactionCommand command = TransactionCommand.income(Money.parse("12.34"), account,
                    category, LocalDateTime.of(2026, 10, 11, 9, 0)).withRemark("PRIVATE_MARKER")
                    .confirmedByUser();
            fixture.services.familyFinanceService().createTransaction(fixture.member, command,
                    DataVisibility.PRIVATE);

            DateRange range = new DateRange(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31));
            assertEquals(Money.ZERO, fixture.services.familyFinanceService().totals(fixture.admin, range).income());
            assertEquals(Money.parse("12.34"),
                    fixture.services.familyFinanceService().totals(fixture.member, range).income());

            Path exports = temp.resolve("exports");
            ExportService.ExportResult adminCsv = fixture.services.authorizedExportService()
                    .exportCsv(fixture.admin, TxnQuery.all(), exports);
            ExportService.ExportResult memberCsv = fixture.services.authorizedExportService()
                    .exportCsv(fixture.member, TxnQuery.all(), exports);
            assertEquals(0, adminCsv.rows());
            assertFalse(Files.readString(adminCsv.file(), StandardCharsets.UTF_8).contains("PRIVATE_MARKER"));
            assertEquals(1, memberCsv.rows());
            assertTrue(Files.readString(memberCsv.file(), StandardCharsets.UTF_8).contains("PRIVATE_MARKER"));

            ExportService.ExportResult adminXlsx = fixture.services.authorizedExportService()
                    .exportXlsx(fixture.admin, TxnQuery.all(), exports);
            try (var workbook = WorkbookFactory.create(adminXlsx.file().toFile())) {
                assertEquals(1, workbook.getSheetAt(0).getPhysicalNumberOfRows());
            }
        }
    }

    @Test
    void sharedAccountTransactionsAreFamilyVisibleAndMixedScopeTransferIsRejected() {
        try (Fixture fixture = fixture()) {
            long shared = fixture.services.familyFinanceService().createAccount(fixture.admin,
                    new AccountService.CreateCommand("家庭钱包", AccountType.CASH, Money.ZERO, null),
                    DataVisibility.FAMILY);
            long privateAccount = fixture.services.familyFinanceService().createAccount(fixture.member,
                    new AccountService.CreateCommand("个人钱包", AccountType.CASH, Money.ZERO, null),
                    DataVisibility.PRIVATE);
            long category = fixture.services.categories().findAll().stream()
                    .filter(item -> item.type() == CategoryType.INCOME && item.level() == 2)
                    .findFirst().orElseThrow().id();
            fixture.services.familyFinanceService().createTransaction(fixture.member,
                    TransactionCommand.income(Money.parse("88"), shared, category,
                            LocalDateTime.of(2026, 10, 11, 10, 0)).confirmedByUser(),
                    DataVisibility.PRIVATE);
            assertEquals(1, fixture.services.familyFinanceService()
                    .transactions(fixture.admin, TxnQuery.all()).totalCount());

            assertThrows(com.billing.infra.BusinessException.class,
                    () -> fixture.services.familyFinanceService().createTransaction(fixture.member,
                            TransactionCommand.transfer(Money.parse("10"), privateAccount, shared,
                                    LocalDateTime.of(2026, 10, 11, 11, 0)).confirmedByUser(),
                            DataVisibility.PRIVATE));
        }
    }

    @Test
    void budgetUsageUsesOnlyAuthorizedTransactionsAndPrivateBudgetCannotBeOverwritten() {
        try (Fixture fixture = fixture()) {
            long account = fixture.services.familyFinanceService().createAccount(fixture.member,
                    new AccountService.CreateCommand("个人日常", AccountType.CASH, Money.ZERO, null),
                    DataVisibility.PRIVATE);
            long category = fixture.services.categories().findAll().stream()
                    .filter(item -> item.type() == CategoryType.EXPENSE && item.level() == 2)
                    .findFirst().orElseThrow().id();
            fixture.services.familyFinanceService().saveBudget(fixture.member, BudgetPeriod.MONTH,
                    "2026-10", category, Money.parse("500"), 80, 100, 120, null,
                    DataVisibility.PRIVATE);
            fixture.services.familyFinanceService().createTransaction(fixture.member,
                    TransactionCommand.expense(Money.parse("123.45"), account, category,
                            LocalDateTime.of(2026, 10, 11, 8, 0)).confirmedByUser(),
                    DataVisibility.PRIVATE);

            assertEquals(Money.parse("123.45"), fixture.services.familyFinanceService()
                    .budgetUsages(fixture.member, BudgetPeriod.MONTH, "2026-10")
                    .get(0).used());
            assertTrue(fixture.services.familyFinanceService()
                    .budgetUsages(fixture.admin, BudgetPeriod.MONTH, "2026-10").isEmpty());
            assertThrows(AccessDeniedException.class,
                    () -> fixture.services.familyFinanceService().saveBudget(fixture.admin,
                            BudgetPeriod.MONTH, "2026-10", category, Money.parse("999"),
                            80, 100, 120, null, DataVisibility.FAMILY));
        }
    }

    @Test
    void recurringDraftAndConfirmedTransactionKeepPrivateOwnership() {
        try (Fixture fixture = fixture()) {
            long account = fixture.services.familyFinanceService().createAccount(fixture.member,
                    new AccountService.CreateCommand("固定支出账户", AccountType.CASH,
                            Money.parse("1000"), null), DataVisibility.PRIVATE);
            long category = fixture.services.categories().findAll().stream()
                    .filter(item -> item.type() == CategoryType.EXPENSE && item.level() == 2)
                    .findFirst().orElseThrow().id();
            fixture.services.familyFinanceService().createRecurringRule(fixture.member,
                    "私人月费", com.billing.domain.TxnType.EXPENSE, Money.parse("20"), account,
                    category, RecurrenceFrequency.MONTHLY, 1, LocalDate.of(2026, 10, 11),
                    null, null, DataVisibility.PRIVATE);
            fixture.services.familyFinanceService().generateDueRecurring(fixture.member,
                    LocalDate.of(2026, 10, 11));

            assertEquals(1, fixture.services.familyFinanceService()
                    .pendingRecurringCount(fixture.member));
            assertEquals(0, fixture.services.familyFinanceService()
                    .pendingRecurringCount(fixture.admin));
            var pending = fixture.services.familyFinanceService()
                    .pendingRecurringRows(fixture.member).get(0);
            TransactionCommand command = TransactionCommand.expense(Money.parse("20"), account,
                    category, LocalDateTime.of(2026, 10, 11, 9, 0)).confirmedByUser();
            fixture.services.familyFinanceService().confirmRecurring(fixture.member,
                    pending.occurrence().id(), command);

            assertEquals(1, fixture.services.familyFinanceService()
                    .transactions(fixture.member, TxnQuery.all()).totalCount());
            assertEquals(0, fixture.services.familyFinanceService()
                    .transactions(fixture.admin, TxnQuery.all()).totalCount());
        }
    }

    @Test
    void guestCannotWriteAndMemberCannotAdministerIdentities() {
        try (Fixture fixture = fixture()) {
            long guestMember = fixture.services.memberService().create("访客", null);
            long guestIdentity = fixture.services.authenticationService().registerIdentity(
                    fixture.admin, guestMember, FamilyRole.GUEST);
            fixture.services.authenticationService().initializeCredential(guestIdentity, "PIN",
                    "246802".toCharArray());
            AccessContext guest = fixture.services.authenticationService().authenticate(
                    guestIdentity, "246802".toCharArray());

            assertThrows(AccessDeniedException.class,
                    () -> fixture.services.familyFinanceService().createAccount(guest,
                            new AccountService.CreateCommand("越权账户", AccountType.CASH,
                                    Money.ZERO, null), DataVisibility.PRIVATE));
            assertThrows(AccessDeniedException.class,
                    () -> fixture.services.familyCollaborationService().createMember(
                            fixture.member, "越权成员", FamilyRole.MEMBER));
        }
    }

    private Fixture fixture() {
        Database database = Database.open(TempDb.paths(temp), AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        AppServices services = AppServices.create(database, TempDb.paths(temp), AppVersion.VERSION, CLOCK);
        long adminId = services.authenticationService().identities().get(0).id();
        services.authenticationService().initializeCredential(adminId, "PIN", "482913".toCharArray());
        AccessContext admin = services.authenticationService().authenticate(adminId, "482913".toCharArray());
        long memberId = services.memberService().create("家庭成员", null);
        long identity = services.authenticationService().registerIdentity(admin, memberId, FamilyRole.MEMBER);
        services.authenticationService().initializeCredential(identity, "PIN", "135790".toCharArray());
        AccessContext member = services.authenticationService().authenticate(identity, "135790".toCharArray());
        return new Fixture(database, services, admin, member);
    }

    private record Fixture(Database database, AppServices services, AccessContext admin,
                           AccessContext member) implements AutoCloseable {
        @Override public void close() { database.close(); }
    }
}
