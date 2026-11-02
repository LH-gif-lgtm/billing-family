package com.billing.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.domain.DataVisibility;
import com.billing.domain.Money;
import com.billing.domain.SecuredResourceType;
import com.billing.repository.AuditLogRepository;
import com.billing.repository.LegacyAccessScanRepository;
import com.billing.repository.FamilySecurityRepository;
import com.billing.repository.MemberRepository;
import com.billing.support.TempDb;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.time.Clock;
import java.time.LocalDate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 旧版资源授权缺口的诊断/受控修复/幂等性回归。 */
class LegacyAccessRepairServiceTest {

    @TempDir Path temp;

    private AppPaths paths;
    private Database database;
    private AppServices services;
    private LegacyAccessRepairService repair;

    @BeforeEach
    void setUp() {
        paths = TempDb.paths(temp);
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        services = AppServices.create(database, paths, AppVersion.VERSION);
        long identityId = services.authenticationService().identities().get(0).id();
        services.authenticationService().initializeCredential(identityId, "PIN", "482913".toCharArray());
        services.securitySession().switchTo(
                services.authenticationService().authenticate(identityId, "482913".toCharArray()));
        AuditService audit = new AuditService(new AuditLogRepository(database.connections()),
                database.transactions(), AppVersion.VERSION);
        repair = new LegacyAccessRepairService(database.connections(), database.transactions(),
                new MemberRepository(database.connections()), audit,
                new SafetySnapshotService(database.connections(), paths.backupDir(),
                        database.schemaVersion()), Clock.systemDefaultZone());
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    @Test
    @DisplayName("缺失授权：默认只诊断；显式确认后才补写；重复执行不重复写，已有授权不覆盖")
    void diagnoseThenRepairIsExplicitAndIdempotent() throws Exception {
        var actor = services.securitySession().requireCurrent();
        long cashId = services.accounts().findByName("现金").orElseThrow().id();
        long categoryId = services.categoryService().resolveByName(
                "买菜", com.billing.domain.CategoryType.EXPENSE).orElseThrow().id();
        long txnId = services.familyFinanceService().createTransaction(actor,
                TransactionCommand.expense(Money.parse("18.00"), cashId, categoryId,
                        LocalDate.of(2026, 10, 2).atTime(12, 0))
                        .withRemark("旧版缺口测试").confirmedByUser(),
                DataVisibility.PRIVATE).txnId();
        long bankId = services.familyFinanceService().createAccount(actor,
                new AccountService.CreateCommand("测试银行卡",
                        com.billing.domain.AccountType.BANK_CARD, Money.parse("100"), null),
                DataVisibility.PRIVATE);
        deleteAccess(SecuredResourceType.TXN, txnId);
        deleteAccess(SecuredResourceType.ACCOUNT, cashId);

        LegacyAccessRepairService.Diagnosis before = repair.diagnose();
        assertTrue(before.totalMissing() >= 2,
                "必须诊断出被删除的账户与账单授权：" + before.describe());
        assertEquals(1, before.deterministic(), "账单自带 member_id，可确定归属");
        assertTrue(before.needsConfirmation() >= 1, "账户没有 owner 字段，只能给出待确认建议");

        LegacyAccessRepairService.RepairResult result = repair.repair(actor.memberId(),
                DataVisibility.FAMILY, LegacyAccessRepairService.CONFIRM_WORD);
        assertTrue(result.inserted() >= 2, result.message());
        assertNotNull(result.snapshot(), "修复前必须生成快照");
        assertTrue(java.nio.file.Files.exists(result.snapshot()));
        assertEquals(0, result.remaining().totalMissing(), "修复后不应再有缺口");
        assertEquals(DataVisibility.FAMILY,
                services.familySecurity().access(SecuredResourceType.TXN, txnId)
                        .orElseThrow().visibility());
        assertEquals(DataVisibility.PRIVATE,
                services.familySecurity().access(SecuredResourceType.ACCOUNT, bankId)
                        .orElseThrow().visibility(),
                "修复只补缺口，不得覆盖已有的 PRIVATE 授权");

        LegacyAccessRepairService.RepairResult second = repair.repair(actor.memberId(),
                DataVisibility.FAMILY, LegacyAccessRepairService.CONFIRM_WORD);
        assertEquals(0, second.inserted(), "重复修复必须幂等");
        assertEquals(0, second.remaining().totalMissing());
    }

    @Test
    @DisplayName("事务中途失败：已插入的授权随事务回滚，快照保留")
    void failureDuringInsertRollsBackAllInsertedAccess() throws Exception {
        var actor = services.securitySession().requireCurrent();
        long cashId = services.accounts().findByName("现金").orElseThrow().id();
        long categoryId = services.categoryService().resolveByName(
                "买菜", com.billing.domain.CategoryType.EXPENSE).orElseThrow().id();
        long txnId = services.familyFinanceService().createTransaction(actor,
                TransactionCommand.expense(Money.parse("18.00"), cashId, categoryId,
                        LocalDate.of(2026, 10, 2).atTime(12, 0))
                        .withRemark("回滚测试").confirmedByUser(),
                DataVisibility.PRIVATE).txnId();
        deleteAccess(SecuredResourceType.ACCOUNT, cashId);
        deleteAccess(SecuredResourceType.TXN, txnId);

        int[] calls = {0};
        LegacyAccessScanRepository failingRepository =
                new LegacyAccessScanRepository(database.connections()) {
                    @Override
                    public int insertIfMissing(SecuredResourceType type, long resourceId,
                            long ownerMemberId, DataVisibility visibility,
                            java.time.LocalDateTime now) {
                        if (++calls[0] == 1) {
                            return super.insertIfMissing(type, resourceId, ownerMemberId,
                                    visibility, now);
                        }
                        throw new IllegalStateException("injected insert failure");
                    }
                };
        LegacyAccessRepairService failingRepair = new LegacyAccessRepairService(
                database.connections(), database.transactions(),
                new MemberRepository(database.connections()),
                new AuditService(new AuditLogRepository(database.connections()),
                        database.transactions(), AppVersion.VERSION),
                new SafetySnapshotService(database.connections(), paths.backupDir(),
                        database.schemaVersion()), Clock.systemDefaultZone(), failingRepository);

        assertThrows(com.billing.infra.BusinessException.class,
                () -> failingRepair.repair(actor.memberId(), DataVisibility.FAMILY,
                        LegacyAccessRepairService.CONFIRM_WORD));
        assertTrue(services.familySecurity().access(SecuredResourceType.ACCOUNT, cashId).isEmpty(),
                "事务失败后不得留下半成品授权");
        assertTrue(services.familySecurity().access(SecuredResourceType.TXN, txnId).isEmpty());
        assertTrue(java.nio.file.Files.list(paths.backupDir())
                        .anyMatch(file -> file.getFileName().toString()
                                .contains("PRE_LEGACY_ACCESS_REPAIR")),
                "修复前快照必须保留");
    }

    @Test
    @DisplayName("多成员家庭：UNKNOWN_OWNER 行不会被写入任何授权，哪怕显式给了确认词")
    void unknownOwnerStaysIsolatedInMultiMemberHousehold() throws Exception {
        var actor = services.securitySession().requireCurrent();
        services.familyCollaborationService().createMember(actor, "第二成员",
                com.billing.domain.FamilyRole.MEMBER);
        long cashId = services.accounts().findByName("现金").orElseThrow().id();
        deleteAccess(SecuredResourceType.ACCOUNT, cashId);

        LegacyAccessRepairService.Diagnosis before = repair.diagnose();
        assertTrue(before.unknownOwner() >= 1, before.describe());
        LegacyAccessRepairService.RepairResult result = repair.repair(actor.memberId(),
                DataVisibility.FAMILY, LegacyAccessRepairService.CONFIRM_WORD);
        assertEquals(0, result.inserted(), "UNKNOWN_OWNER 不得被自动写入");
        assertTrue(result.skippedUnknownOwner() >= 1);
        assertEquals(null, result.snapshot(), "没有可安全修复目标时不应产生写入快照");
        assertTrue(services.familySecurity().access(SecuredResourceType.ACCOUNT, cashId).isEmpty(),
                "缺口必须继续保持隔离");
    }

    private void deleteAccess(SecuredResourceType type, long id) throws Exception {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                "DELETE FROM resource_access WHERE resource_type=? AND resource_id=?")) {
            ps.setString(1, type.name());
            ps.setLong(2, id);
            ps.executeUpdate();
        }
    }
}
