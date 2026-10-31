package com.billing.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.domain.ActiveStatus;
import com.billing.domain.Category;
import com.billing.domain.CategoryType;
import com.billing.domain.FamilyRole;
import com.billing.infra.BusinessException;
import com.billing.service.CategoryService;
import com.billing.support.TempDb;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * PERM-P0-CATEGORY-01 回归：分类写的角色边界。
 *
 * <p>口径（第四阶段权限附录，2026-10-30 补充决策）：家庭模式下管理员与普通成员可维护
 * 分类，访客只读。守卫位于 {@code CategoryService} 自身（会话感知），因此即使绕过
 * UI/ViewModel 直接调用服务，访客与失效会话同样被拒。
 *
 * <p>V2 只有家庭身份模式。默认分类由迁移 SQL 初始化；用户分类写入从不允许匿名。
 */
class CategoryAuthorizationTest {

    @TempDir
    Path temp;

    private Database database;
    private AppServices services;
    private AccessContext admin;
    private AccessContext member;
    private AccessContext guest;
    private long seededCategoryId;
    private final TestClock clock = new TestClock();

    @BeforeEach
    void setUp() {
        AppPaths paths = TempDb.paths(temp);
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        services = AppServices.create(database, paths, AppVersion.VERSION, clock);

        long adminId = services.authenticationService().identities().get(0).id();
        services.authenticationService().initializeCredential(adminId, "PIN", "357735".toCharArray());
        admin = services.authenticationService().authenticate(adminId, "357735".toCharArray());
        services.securitySession().switchTo(admin);
        member = register("补验成员B", FamilyRole.MEMBER, "468864");
        guest = register("补验访客D", FamilyRole.GUEST, "579975");
        seededCategoryId = cat().create(new CategoryService.CreateCommand(
                "补验买菜", CategoryType.EXPENSE, null, null));
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    private AccessContext register(String name, FamilyRole role, String pin) {
        long memberId = services.memberService().create(name, null);
        long identityId = services.authenticationService().registerIdentity(
                services.securitySession().currentOrNull(), memberId, role);
        services.authenticationService().initializeCredential(identityId, "PIN", pin.toCharArray());
        return services.authenticationService().authenticate(identityId, pin.toCharArray());
    }

    private CategoryService cat() {
        return services.categoryService();
    }

    private String categorySnapshot() {
        return cat().listAll().stream()
                .map(Category::toString)
                .sorted()
                .collect(Collectors.joining("|"));
    }

    private long auditCategorySuccessCount() {
        return services.privilegedOperations()
                .auditLogs(services.securitySession().requireCurrent(), 1, 500).items().stream()
                .filter(log -> log.action().name().startsWith("CATEGORY"))
                .filter(log -> "SUCCESS".equals(log.result()))
                .count();
    }

    // ================= 允许矩阵 =================

    @Test
    @DisplayName("管理员创建分类成功")
    void adminCreatesCategorySucceeds() {
        long id = cat().create(new CategoryService.CreateCommand(
                "管理员类", CategoryType.EXPENSE, null, null));
        assertNotNull(cat().require(id));
        assertEquals("管理员类", cat().require(id).name());
    }

    @Test
    @DisplayName("普通成员创建分类成功")
    void memberCreatesCategorySucceeds() {
        services.securitySession().switchTo(member);
        long id = cat().create(new CategoryService.CreateCommand(
                "成员买菜", CategoryType.EXPENSE, null, null));
        assertEquals("成员买菜", cat().require(id).name());
    }

    // ================= 访客拒绝 =================

    @Test
    @DisplayName("访客创建分类被拒")
    void guestCreateRejected() {
        services.securitySession().switchTo(guest);
        assertThrows(AccessDeniedException.class, () -> cat().create(
                new CategoryService.CreateCommand("访客类", CategoryType.EXPENSE, null, null)));
    }

    @Test
    @DisplayName("访客修改分类被拒")
    void guestUpdateRejected() {
        services.securitySession().switchTo(guest);
        assertThrows(AccessDeniedException.class,
                () -> cat().update(seededCategoryId, "访客改名", 0, null));
    }

    @Test
    @DisplayName("访客停用分类被拒")
    void guestDeactivateRejected() {
        services.securitySession().switchTo(guest);
        assertThrows(AccessDeniedException.class, () -> cat().deactivate(seededCategoryId));
    }

    @Test
    @DisplayName("访客恢复分类被拒（分类先由管理员合法停用）")
    void guestActivateRejected() {
        long other = cat().create(new CategoryService.CreateCommand(
                "待恢复类", CategoryType.EXPENSE, null, null));
        cat().deactivate(other);
        services.securitySession().switchTo(guest);
        assertThrows(AccessDeniedException.class, () -> cat().activate(other));
        assertEquals(ActiveStatus.INACTIVE, cat().require(other).status(),
                "被拒的恢复不得改变分类状态");
    }

    @Test
    @DisplayName("访客全部写尝试后分类表内容不变，且不产生成功的分类审计记录")
    void guestAttemptsLeaveCategoriesAndSuccessAuditUnchanged() {
        long auditBefore = auditCategorySuccessCount();
        String before = categorySnapshot();

        services.securitySession().switchTo(guest);
        assertThrows(AccessDeniedException.class, () -> cat().create(
                new CategoryService.CreateCommand("访客类", CategoryType.EXPENSE, null, null)));
        assertThrows(AccessDeniedException.class,
                () -> cat().update(seededCategoryId, "访客改名", 0, null));
        assertThrows(AccessDeniedException.class, () -> cat().deactivate(seededCategoryId));
        assertThrows(AccessDeniedException.class, () -> cat().activate(seededCategoryId));

        assertEquals(before, categorySnapshot(), "访客写尝试不得改变任何分类行");
        services.securitySession().switchTo(admin);
        assertEquals(auditBefore, auditCategorySuccessCount(),
                "被拒绝的操作不得产生成功的分类审计记录");
    }

    // ================= 会话有效性 =================

    @Test
    @DisplayName("会话被吊销后（无效会话）分类写被拒")
    void revokedSessionRejected() {
        services.securitySession().switchTo(guest);
        AccessContext guestNow = services.securitySession().requireCurrent();
        services.authenticationService().logout(guestNow);
        assertThrows(AccessDeniedException.class, () -> cat().deactivate(seededCategoryId));
    }

    @Test
    @DisplayName("切换身份后权限立即变化：同一服务实例对访客拒、对成员放行")
    void permissionFollowsIdentitySwitch() {
        services.securitySession().switchTo(guest);
        assertThrows(AccessDeniedException.class, () -> cat().create(
                new CategoryService.CreateCommand("切换类", CategoryType.EXPENSE, null, null)));
        services.securitySession().switchTo(member);
        long id = cat().create(new CategoryService.CreateCommand(
                "切换类", CategoryType.EXPENSE, null, null));
        assertNotEquals(seededCategoryId, id);
    }

    // ================= 业务规则不回归 =================

    @Test
    @DisplayName("系统分类保护不回归：管理员停用系统分类仍被业务规则拒绝")
    void systemCategoryStillProtected() {
        Category system = cat().listAll().stream()
                .filter(Category::isSystem).findFirst().orElseThrow();
        assertThrows(BusinessException.class, () -> cat().deactivate(system.id()));
        assertEquals(ActiveStatus.ACTIVE, cat().require(system.id()).status());
    }

    @Test
    @DisplayName("父子分类停用规则不回归：停用一级分类连同子分类一起停用")
    void parentChildDeactivateRulePreserved() {
        long root = cat().create(new CategoryService.CreateCommand(
                "补验父类", CategoryType.EXPENSE, null, null));
        cat().create(new CategoryService.CreateCommand(
                "补验子类", CategoryType.EXPENSE, root, null));
        int affected = cat().deactivate(root);
        assertEquals(2, affected, "一级分类停用应连同子分类");
        assertEquals(ActiveStatus.INACTIVE, cat().require(root).status());
        List<Category> children = cat().listAll().stream()
                .filter(c -> c.parentId() != null && c.parentId() == root).toList();
        assertTrue(children.stream().allMatch(c -> c.status() == ActiveStatus.INACTIVE),
                "子分类应随父分类一起停用");
    }

    // ================= V2 不存在匿名/非家庭运行模式 =================

    @Test
    @DisplayName("全新 V2 账本未登录时五个分类写方法全部拒绝")
    void freshFamilyModeWithoutLoginRejectsAllWrites() {
        AppPaths paths = TempDb.paths(temp.resolve("non-family"));
        try (Database standalone = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION)) {
            AppServices standaloneServices = AppServices.create(
                    standalone, paths, AppVersion.VERSION);
            assertNull(standaloneServices.securitySession().currentOrNull(),
                    "前提：该上下文从未登录");
            assertAllWritesDenied(standaloneServices, standalone);
        }
    }

    private void assertAllWritesDenied(AppServices tested, Database db) {
        var service = tested.categoryService();
        var before = service.listAll();
        String auditBefore = auditSnapshot(db);
        long id = before.stream().filter(c -> !c.isProtected()).findFirst().orElseThrow().id();
        assertThrows(AccessDeniedException.class, () -> service.create(
                new CategoryService.CreateCommand("未授权新增", CategoryType.EXPENSE, null, null)));
        assertThrows(AccessDeniedException.class, () -> service.update(id, "未授权改名", 999, "x"));
        assertThrows(AccessDeniedException.class, () -> service.deactivate(id));
        assertThrows(AccessDeniedException.class, () -> service.activate(id));
        assertThrows(AccessDeniedException.class, () -> service.updateSortOrder(id, 999));
        assertEquals(before, service.listAll(), "包含排序、图标、更新时间在内的全部分类字段必须不变");
        assertEquals(auditBefore, auditSnapshot(db), "拒绝发生在业务事务和成功审计之前");
    }

    private String auditSnapshot(Database db) {
        try (var statement = db.connections().writeConnection().prepareStatement(
                "SELECT * FROM audit_log ORDER BY id"); var rows = statement.executeQuery()) {
            StringBuilder snapshot = new StringBuilder();
            while (rows.next()) {
                for (int i = 1; i <= rows.getMetaData().getColumnCount(); i++) {
                    snapshot.append(rows.getString(i)).append('|');
                }
                snapshot.append('\n');
            }
            return snapshot.toString();
        } catch (java.sql.SQLException failure) { throw new AssertionError(failure); }
    }

    @Test
    void guestSortingAndAllOtherWritesLeaveDatabaseUnchanged() {
        services.securitySession().switchTo(guest);
        assertAllWritesDenied(services, database);
    }

    @Test
    void logoutRejectsAllWritesThroughRetainedService() {
        CategoryService retained = cat();
        services.securitySession().logout();
        assertEquals(retained, cat());
        assertAllWritesDenied(services, database);
    }

    @Test
    void revokedWriterSessionRejectsAllWrites() {
        services.authenticationService().logout(admin);
        assertAllWritesDenied(services, database);
    }

    @Test
    void expiredWriterSessionRejectsAllWritesAtTwelveHours() {
        clock.advance(Duration.ofHours(12));
        assertAllWritesDenied(services, database);
    }

    @Test
    void disabledMemberCannotWriteThroughOldServiceReference() {
        services.securitySession().switchTo(member);
        services.authenticationService().deactivate(admin, member.identityId());
        assertAllWritesDenied(services, database);
    }

    @Test
    void downgradedWriterRoleCannotUseLoginTimeRoleSnapshot() {
        services.securitySession().switchTo(member);
        services.authenticationService().changeRole(admin, member.identityId(), FamilyRole.GUEST);
        assertAllWritesDenied(services, database);
    }

    @Test
    void adminCanPerformAllFiveWrites() { assertLegalWrites(admin); }

    @Test
    void memberCanPerformAllFiveWrites() { assertLegalWrites(member); }

    private void assertLegalWrites(AccessContext actor) {
        services.securitySession().switchTo(actor);
        long id = cat().create(new CategoryService.CreateCommand("合法排序", CategoryType.EXPENSE, null, null));
        cat().update(id, "合法改名", 12, "leaf");
        assertEquals("合法改名", cat().require(id).name());
        cat().updateSortOrder(id, 53);
        assertEquals(53, cat().require(id).sortOrder());
        assertEquals(1, cat().deactivate(id));
        assertEquals(ActiveStatus.INACTIVE, cat().require(id).status());
        assertEquals(1, cat().activate(id));
        assertEquals(ActiveStatus.ACTIVE, cat().require(id).status());
        assertEquals(53, cat().require(id).sortOrder());
    }

    @Test
    void queuedOldWriterCannotBorrowNewWriterIdentity() throws Exception {
        assertQueuedWriteRejected(() -> services.securitySession().switchTo(member));
    }

    @Test
    void queuedWriteRechecksSessionRevocation() throws Exception {
        assertQueuedWriteRejected(() -> services.authenticationService().logout(admin));
    }

    @Test
    void queuedWriteRechecksLogout() throws Exception {
        assertQueuedWriteRejected(() -> services.securitySession().logout());
    }

    private void assertQueuedWriteRejected(Runnable invalidate) throws Exception {
        // 使用既有事务锁构造确定性排队，不加产品测试后门、不用 sleep 猜时序。
        var field = com.billing.db.TxManager.class.getDeclaredField("writeLock");
        field.setAccessible(true);
        ReentrantLock lock = (ReentrantLock) field.get(database.transactions());
        var before = cat().listAll();
        String auditBefore = auditSnapshot(database);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CountDownLatch finished = new CountDownLatch(1);
        Thread worker = new Thread(() -> {
            try { cat().updateSortOrder(seededCategoryId, 803); }
            catch (Throwable thrown) { failure.set(thrown); }
            finally { finished.countDown(); }
        });
        lock.lock();
        try {
            worker.start();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (!lock.hasQueuedThread(worker) && finished.getCount() != 0
                    && System.nanoTime() < deadline) Thread.onSpinWait();
            assertTrue(lock.hasQueuedThread(worker), "分类操作必须已通过初查且等待事务锁");
            invalidate.run();
        } finally { lock.unlock(); }
        assertTrue(finished.await(10, TimeUnit.SECONDS), "后台写操作必须终止");
        assertTrue(failure.get() instanceof AccessDeniedException, String.valueOf(failure.get()));
        assertEquals(before, cat().listAll());
        assertEquals(auditBefore, auditSnapshot(database));
    }

    private static final class TestClock extends Clock {
        private Instant value = Instant.parse("2026-10-30T02:00:00Z");
        void advance(Duration duration) { value = value.plus(duration); }
        @Override public ZoneId getZone() { return ZoneId.of("Asia/Shanghai"); }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(value, zone); }
        @Override public Instant instant() { return value; }
    }
}
