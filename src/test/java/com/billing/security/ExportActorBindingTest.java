package com.billing.security;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.domain.DataVisibility;
import com.billing.domain.FamilyRole;
import com.billing.domain.Money;
import com.billing.domain.TxnQuery;
import com.billing.service.TransactionCommand;
import com.billing.support.TempDb;
import com.billing.ui.viewmodel.ImportExportViewModel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * F-3 导出身份绑定定向回归（修复后）：CSV/XLSX 导出使用调用方在发起时捕获的 actor。
 *
 * <p>红测证据（修复前）：切换吊销后旧签名导出以执行时身份成功（2/2 失败，nothing thrown）；
 * 修复后已吊销的捕获 actor 在读取数据前被拒绝且零文件副作用。
 */
class ExportActorBindingTest {

    @TempDir
    Path temp;

    private Database database;
    private AppServices services;
    private AppPaths paths;
    private AccessContext admin;
    private AccessContext member;
    private AccessContext guest;
    private ImportExportViewModel vm;
    private Path exportDir;

    @BeforeEach
    void setUp() throws Exception {
        paths = TempDb.paths(temp);
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        services = AppServices.create(database, paths, AppVersion.VERSION);
        long adminId = services.authenticationService().identities().get(0).id();
        services.authenticationService().initializeCredential(adminId, "PIN", "135791".toCharArray());
        admin = services.authenticationService().authenticate(adminId, "135791".toCharArray());
        services.securitySession().switchTo(admin);
        member = contextForNewMember("导出成员B", FamilyRole.MEMBER, "246824");
        guest = contextForNewMember("导出访客D", FamilyRole.GUEST, "369369");

        long cash = services.accounts().findByName("现金").orElseThrow().id();
        long food = services.categoryService().resolveByName("买菜",
                com.billing.domain.CategoryType.EXPENSE).orElseThrow().id();
        services.familyFinanceService().createTransaction(admin,
                TransactionCommand.expense(Money.parse("11.00"), cash, food,
                        LocalDate.now().atTime(9, 0)).withRemark("家庭支出").confirmedByUser(),
                DataVisibility.FAMILY);
        services.familyFinanceService().createTransaction(admin,
                TransactionCommand.expense(Money.parse("22.00"), cash, food,
                        LocalDate.now().atTime(10, 0)).withRemark("私人支出").confirmedByUser(),
                DataVisibility.PRIVATE);
        services.securitySession().switchTo(admin);

        exportDir = Files.createDirectories(temp.resolve("export"));
        vm = new ImportExportViewModel(
                services.importService(), services.exportService(), services.accountService(),
                services.categoryService(), services.authorizedExportService(),
                services.privilegedOperations(), services.familyFinanceService(),
                services.securitySession());
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    private AccessContext contextForNewMember(String name, FamilyRole role, String pin) {
        long memberId = services.familyCollaborationService().createMember(admin, name, role);
        services.authenticationService().initializeCredential(memberId, "PIN", pin.toCharArray());
        return services.authenticationService().authenticate(memberId, pin.toCharArray());
    }

    private long fileCount() throws Exception {
        try (var stream = Files.list(exportDir)) {
            return stream.filter(Files::isRegularFile).count();
        }
    }

    private Path newestFile() throws Exception {
        try (var stream = Files.list(exportDir)) {
            return stream.filter(Files::isRegularFile)
                    .max(java.util.Comparator.comparingLong(p -> p.toFile().lastModified()))
                    .orElseThrow();
        }
    }

    private long txnCount() {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM txn");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private long successAuditCount() {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM audit_log WHERE result = ?")) {
            ps.setString(1, "SUCCESS");
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    // ==== A/C：正常导出与权限范围 ====

    @Test
    @DisplayName("A1/A5：管理员 CSV 导出成功，包含家庭+私人两笔（3 行=表头+2 数据）")
    void adminCsvExportSucceedsWithFullScope() throws Exception {
        vm.exportCsv(admin, TxnQuery.builder().build(), exportDir);
        assertEquals(1, fileCount());
        assertEquals(3, Files.readAllLines(newestFile()).size(),
                "管理员可见两笔账单（含私人）");
    }

    @Test
    @DisplayName("A2：管理员 XLSX 导出成功生成文件")
    void adminXlsxExportSucceeds() throws Exception {
        vm.exportXlsx(admin, TxnQuery.builder().build(), exportDir);
        assertEquals(1, fileCount());
        assertTrue(Files.size(newestFile()) > 0);
    }

    @Test
    @DisplayName("A3/C2/C3：普通成员仅导出授权范围（家庭行，排除管理员私人数据）")
    void memberExportsOnlyAuthorizedRows() throws Exception {
        services.securitySession().switchTo(member);
        vm.exportCsv(member, TxnQuery.builder().build(), exportDir);
        assertEquals(2, Files.readAllLines(newestFile()).size(),
                "成员只见家庭可见的 1 笔（排除私人行）");
    }

    @Test
    @DisplayName("A4：访客按现有策略导出家庭可见行")
    void guestExportsFamilyVisibleRows() throws Exception {
        services.securitySession().switchTo(guest);
        vm.exportCsv(guest, TxnQuery.builder().build(), exportDir);
        assertEquals(2, Files.readAllLines(newestFile()).size(), "访客可见家庭行");
    }

    @Test
    @DisplayName("C5：CSV 与 XLSX 使用同一授权边界（同 actor 均成功）")
    void csvAndXlsxShareAuthorizationBoundary() throws Exception {
        vm.exportCsv(member, TxnQuery.builder().build(), exportDir);
        vm.exportXlsx(member, TxnQuery.builder().build(), exportDir);
        assertEquals(2, fileCount(), "两个格式各生成一个文件");
    }

    // ==== B：身份绑定与切换（修复后新签名） ====

    @Test
    @DisplayName("B1/B2/D1：切换吊销后，捕获的 A actor 导出被拒绝且不生成文件")
    void revokedCapturedActorRejectedForCsv() throws Exception {
        services.securitySession().switchAndRevoke(services.authenticationService()::logout, member);
        long before = fileCount();
        long txns = txnCount();
        long audits = successAuditCount();

        assertThrows(AccessDeniedException.class,
                () -> vm.exportCsv(admin, TxnQuery.builder().build(), exportDir),
                "已吊销的捕获 actor 必须在读取数据前被拒绝");

        assertEquals(before, fileCount(), "拒绝不生成文件");
        assertEquals(txns, txnCount(), "拒绝不修改账单");
        assertEquals(audits, successAuditCount(), "拒绝不产生成功审计");
    }

    @Test
    @DisplayName("B1/B2/D1：切换吊销后 XLSX 同样被拒绝")
    void revokedCapturedActorRejectedForXlsx() throws Exception {
        services.securitySession().switchAndRevoke(services.authenticationService()::logout, member);
        long before = fileCount();
        assertThrows(AccessDeniedException.class,
                () -> vm.exportXlsx(admin, TxnQuery.builder().build(), exportDir));
        assertEquals(before, fileCount());
    }

    @Test
    @DisplayName("B3/B4：旧请求绝不自动改用 B 的身份；B 自身导出仍按 B 的范围工作")
    void oldRequestNeverExecutedAsMember() throws Exception {
        services.securitySession().switchAndRevoke(services.authenticationService()::logout, member);
        long before = fileCount();
        assertThrows(AccessDeniedException.class,
                () -> vm.exportCsv(admin, TxnQuery.builder().build(), exportDir));
        assertEquals(before, fileCount(), "B 不借用 A 的请求执行");

        vm.exportCsv(member, TxnQuery.builder().build(), exportDir);
        assertEquals(before + 1, fileCount(), "B 自己的导出正常");
        assertEquals(2, Files.readAllLines(newestFile()).size(), "B 的范围仅家庭行");
    }

    @Test
    @DisplayName("B5：同身份另一独立会话不受切换吊销影响")
    void sameIdentityOtherSessionUnaffected() {
        AccessContext secondAdminSession = services.authenticationService()
                .authenticate(admin.identityId(), "135791".toCharArray());
        services.securitySession().switchAndRevoke(services.authenticationService()::logout, member);
        assertDoesNotThrow(() -> services.authenticationService()
                .requireActiveSession(secondAdminSession), "A 的另一个会话仍有效");
    }

    @Test
    @DisplayName("E1–E5：正常导出零审计、零账单变更")
    void exportHasNoAuditOrDataSideEffects() throws Exception {
        long txns = txnCount();
        long audits = successAuditCount();
        vm.exportCsv(admin, TxnQuery.builder().build(), exportDir);
        vm.exportXlsx(admin, TxnQuery.builder().build(), exportDir);
        assertEquals(txns, txnCount(), "导出不修改账单");
        assertEquals(audits, successAuditCount(), "导出不产生成功审计");
    }
}
