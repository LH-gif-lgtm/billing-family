package com.billing.support;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.domain.AccountType;
import com.billing.domain.CategoryType;
import com.billing.domain.DataVisibility;
import com.billing.domain.FamilyRole;
import com.billing.domain.Money;
import com.billing.security.AccessContext;
import com.billing.service.AccountService;
import com.billing.service.TransactionCommand;
import java.nio.file.Path;
import java.time.LocalDateTime;

/**
 * 发行准备用的三身份合成账本。明确标注为合成数据，不含真实家庭账本。
 *
 * <p>用法：java -cp "target/test-classes;target/classes;app/*" \
 * com.billing.support.ReleaseReadinessFixture &lt;程序根目录&gt;
 *
 * <p>生成：ADMIN / MEMBER-A / MEMBER-B 三个身份（PIN 482913 / 246802 / 135724），
 * 各自 PRIVATE 账户、家庭账户、不同日期/分类/金额的账单，初始无任何 TXN 授权。
 */
public final class ReleaseReadinessFixture {

    private ReleaseReadinessFixture() {
    }

    public static void main(String[] args) {
        if (args.length < 1) {
            throw new IllegalArgumentException("缺少程序根目录");
        }
        Path root = Path.of(args[0]).toAbsolutePath().normalize();
        AppPaths paths = AppPaths.resolve(root, root);
        try (Database database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION)) {
            AppServices services = AppServices.create(database, paths, AppVersion.VERSION);
            long adminIdentity = services.authenticationService().identities().get(0).id();
            services.authenticationService().initializeCredential(
                    adminIdentity, "PIN", "482913".toCharArray());
            AccessContext admin = services.authenticationService()
                    .authenticate(adminIdentity, "482913".toCharArray());
            services.securitySession().switchTo(admin);

            long memberAIdentity = services.familyCollaborationService()
                    .createMember(admin, "MEMBER-A", FamilyRole.MEMBER);
            services.authenticationService().initializeCredential(
                    memberAIdentity, "PIN", "246802".toCharArray());
            AccessContext memberA = services.authenticationService()
                    .authenticate(memberAIdentity, "246802".toCharArray());

            long memberBIdentity = services.familyCollaborationService()
                    .createMember(admin, "MEMBER-B", FamilyRole.MEMBER);
            services.authenticationService().initializeCredential(
                    memberBIdentity, "PIN", "135724".toCharArray());
            AccessContext memberB = services.authenticationService()
                    .authenticate(memberBIdentity, "135724".toCharArray());

            long familyAccount = services.familyFinanceService().createAccount(admin,
                    new AccountService.CreateCommand("家庭共同账户", AccountType.BANK_CARD,
                            Money.parse("5000.00"), null), DataVisibility.FAMILY);
            long adminPrivate = services.familyFinanceService().createAccount(admin,
                    new AccountService.CreateCommand("管理员私人账户", AccountType.CASH,
                            Money.parse("1000.00"), null), DataVisibility.PRIVATE);
            long memberAPrivate = services.familyFinanceService().createAccount(memberA,
                    new AccountService.CreateCommand("MEMBER-A 私人账户", AccountType.CASH,
                            Money.parse("1000.00"), null), DataVisibility.PRIVATE);
            long memberBPrivate = services.familyFinanceService().createAccount(memberB,
                    new AccountService.CreateCommand("MEMBER-B 私人账户", AccountType.CASH,
                            Money.parse("1000.00"), null), DataVisibility.PRIVATE);

            long food = services.categoryService().resolveByName("买菜", CategoryType.EXPENSE)
                    .orElseThrow().id();
            long rent = services.categoryService().resolveByName("房租", CategoryType.EXPENSE)
                    .orElseThrow().id();

            long aPrivate101 = services.familyFinanceService().createTransaction(memberA,
                    TransactionCommand.expense(Money.parse("123.45"), memberAPrivate, food,
                            LocalDateTime.of(2026, 10, 5, 12, 0))
                            .withRemark("TXN-A-PRIVATE-101").confirmedByUser(),
                    DataVisibility.PRIVATE).txnId();
            long aPrivate102 = services.familyFinanceService().createTransaction(memberA,
                    TransactionCommand.expense(Money.parse("67.89"), memberAPrivate, rent,
                            LocalDateTime.of(2026, 10, 18, 9, 30))
                            .withRemark("TXN-A-PRIVATE-102").confirmedByUser(),
                    DataVisibility.PRIVATE).txnId();
            long aFamily103 = services.familyFinanceService().createTransaction(memberA,
                    TransactionCommand.expense(Money.parse("50.00"), familyAccount, food,
                            LocalDateTime.of(2026, 10, 9, 18, 0))
                            .withRemark("TXN-A-FAMILY-103").confirmedByUser(),
                    DataVisibility.FAMILY).txnId();
            long bPrivate104 = services.familyFinanceService().createTransaction(memberB,
                    TransactionCommand.expense(Money.parse("88.88"), memberBPrivate, food,
                            LocalDateTime.of(2026, 10, 11, 20, 0))
                            .withRemark("TXN-B-PRIVATE-104").confirmedByUser(),
                    DataVisibility.PRIVATE).txnId();
            long adminPrivate105 = services.familyFinanceService().createTransaction(admin,
                    TransactionCommand.expense(Money.parse("99.99"), adminPrivate, rent,
                            LocalDateTime.of(2026, 10, 22, 8, 0))
                            .withRemark("TXN-ADMIN-PRIVATE-105").confirmedByUser(),
                    DataVisibility.PRIVATE).txnId();

            System.out.printf("ADMIN identity=%d member=%d%n", admin.identityId(), admin.memberId());
            System.out.printf("MEMBER-A identity=%d member=%d%n",
                    memberA.identityId(), memberA.memberId());
            System.out.printf("MEMBER-B identity=%d member=%d%n",
                    memberB.identityId(), memberB.memberId());
            System.out.printf("ACCOUNTS family=%d adminPrivate=%d aPrivate=%d bPrivate=%d%n",
                    familyAccount, adminPrivate, memberAPrivate, memberBPrivate);
            System.out.printf("TXNS a101=%d a102=%d a103=%d b104=%d admin105=%d%n",
                    aPrivate101, aPrivate102, aFamily103, bPrivate104, adminPrivate105);
            System.out.println("DATABASE=" + paths.databaseFile());
        }
    }
}
