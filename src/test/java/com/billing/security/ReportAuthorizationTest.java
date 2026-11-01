package com.billing.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.domain.AccountType;
import com.billing.domain.CategoryType;
import com.billing.domain.DataVisibility;
import com.billing.domain.Money;
import com.billing.domain.TxnQuery;
import com.billing.report.AccountFlowReport;
import com.billing.report.CategoryReport;
import com.billing.report.ComparisonMode;
import com.billing.report.ReportPeriod;
import com.billing.report.ReportRequest;
import com.billing.report.ReportStatus;
import com.billing.report.ReportSummary;
import com.billing.report.ReportType;
import com.billing.service.AccountService;
import com.billing.service.TransactionCommand;
import com.billing.support.TempDb;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReportAuthorizationTest {

    private static final Clock CLOCK = Clock.fixed(
            Instant.parse("2026-11-01T04:00:00Z"), ZoneId.of("Asia/Shanghai"));

    @TempDir
    Path temp;

    @Test
    void adminReportExcludesMemberPrivateDataWhileMemberSeesOwn() {
        try (Fixture fixture = fixture()) {
            long familyAccount = fixture.services.familyFinanceService().createAccount(
                    fixture.admin,
                    new AccountService.CreateCommand("家庭钱包", AccountType.CASH, Money.ZERO, null),
                    DataVisibility.FAMILY);
            long privateAccount = fixture.services.familyFinanceService().createAccount(
                    fixture.member,
                    new AccountService.CreateCommand("成员私房钱", AccountType.CASH, Money.ZERO, null),
                    DataVisibility.PRIVATE);
            long food = fixture.services.categoryService().resolveByName("买菜",
                    CategoryType.EXPENSE).orElseThrow().id();

            fixture.services.familyFinanceService().createTransaction(fixture.admin,
                    TransactionCommand.expense(Money.parse("100"), familyAccount, food,
                            LocalDateTime.of(2026, 11, 1, 9, 0)).confirmedByUser(),
                    DataVisibility.PRIVATE);
            fixture.services.familyFinanceService().createTransaction(fixture.member,
                    TransactionCommand.expense(Money.parse("50"), privateAccount, food,
                            LocalDateTime.of(2026, 11, 1, 10, 0)).confirmedByUser(),
                    DataVisibility.PRIVATE);

            ReportRequest summaryRequest = new ReportRequest(ReportType.SUMMARY,
                    ReportPeriod.THIS_MONTH, null, ComparisonMode.NONE, null, 0);
            var adminSummary = fixture.services.reportQueryService()
                    .summary(fixture.admin, summaryRequest);
            var memberSummary = fixture.services.reportQueryService()
                    .summary(fixture.member, summaryRequest);

            assertEquals(ReportStatus.READY, adminSummary.status());
            assertEquals(Money.parse("100"), adminSummary.data().totals().expense(),
                    "管理员只能看到家庭公开账单");
            assertEquals(Money.parse("150"), memberSummary.data().totals().expense(),
                    "成员可看到自己的私人账单和家庭公开账单");

            ReportRequest categoryRequest = new ReportRequest(ReportType.CATEGORY,
                    ReportPeriod.THIS_MONTH, null, ComparisonMode.NONE, CategoryType.EXPENSE, 0);
            var adminCategory = fixture.services.reportQueryService()
                    .categories(fixture.admin, categoryRequest);
            var memberCategory = fixture.services.reportQueryService()
                    .categories(fixture.member, categoryRequest);
            assertEquals(Money.parse("100"), adminCategory.data().total());
            assertEquals(Money.parse("150"), memberCategory.data().total());

            ReportRequest accountRequest = new ReportRequest(ReportType.ACCOUNT_FLOW,
                    ReportPeriod.THIS_MONTH, null, ComparisonMode.NONE, null, 0);
            var adminAccounts = fixture.services.reportQueryService()
                    .accountFlows(fixture.admin, accountRequest);
            var memberAccounts = fixture.services.reportQueryService()
                    .accountFlows(fixture.member, accountRequest);
            assertTrue(adminAccounts.data().rows().stream()
                            .noneMatch(row -> row.accountName().equals("成员私房钱")),
                    "管理员报表不能出现成员 PRIVATE 账户");
            assertTrue(memberAccounts.data().rows().stream()
                            .anyMatch(row -> row.accountName().equals("成员私房钱")));
            AccountFlowReport.Row adminFamily = adminAccounts.data().rows().stream()
                    .filter(row -> row.accountName().equals("家庭钱包")).findFirst().orElseThrow();
            assertEquals(Money.parse("100"), adminFamily.expense());
            assertTrue(adminFamily.periodComplete(),
                    "家庭账户没有隐藏交易时，期间可见流水应完整");

            ReportRequest detailRequest = new ReportRequest(ReportType.DETAIL,
                    ReportPeriod.THIS_MONTH, null, ComparisonMode.NONE, null, 0);
            var adminDetail = fixture.services.reportQueryService()
                    .details(fixture.admin, detailRequest);
            var memberDetail = fixture.services.reportQueryService()
                    .details(fixture.member, detailRequest);
            assertEquals(1, adminDetail.data().rows().size(),
                    "管理员明细不能包含成员私人账户的 50 元");
            assertEquals(2, memberDetail.data().rows().size(),
                    "成员明细应能看到家庭 100 元与自己的 50 元");
            assertTrue(adminDetail.data().rows().stream()
                    .noneMatch(row -> row.amount().equals(Money.parse("50"))));

            fixture.services.authenticationService().logout(fixture.member);
            var revoked = fixture.services.reportQueryService()
                    .summary(fixture.member, summaryRequest);
            assertEquals(ReportStatus.NO_PERMISSION, revoked.status(),
                    "失效会话不能返回旧报表数据或 0 风险");
            assertFalse(revoked.isReady());
        }
    }

    private Fixture fixture() {
        AppPaths paths = TempDb.paths(temp);
        Database database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        AppServices services = AppServices.create(database, paths, AppVersion.VERSION, CLOCK);
        long adminIdentity = services.authenticationService().identities().get(0).id();
        services.authenticationService().initializeCredential(adminIdentity, "PIN",
                "482913".toCharArray());
        AccessContext admin = services.authenticationService().authenticate(adminIdentity,
                "482913".toCharArray());
        long memberId = services.memberService().create("家庭成员", null);
        long memberIdentity = services.authenticationService()
                .registerIdentity(admin, memberId, com.billing.domain.FamilyRole.MEMBER);
        services.authenticationService().initializeCredential(memberIdentity, "PIN",
                "135790".toCharArray());
        AccessContext member = services.authenticationService().authenticate(memberIdentity,
                "135790".toCharArray());
        return new Fixture(database, services, admin, member);
    }

    private record Fixture(Database database, AppServices services, AccessContext admin,
                           AccessContext member) implements AutoCloseable {
        @Override
        public void close() {
            database.close();
        }
    }
}
