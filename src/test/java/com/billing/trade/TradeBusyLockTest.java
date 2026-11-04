package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.db.Database;
import com.billing.db.DbException;
import com.billing.infra.Formatters;
import com.billing.support.TempDb;
import com.billing.trade.domain.Unit;
import com.billing.trade.repository.TradeMasterDataRepository;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

class TradeBusyLockTest {

    @TempDir
    Path temp;

    @Test
    @DisplayName("数据库忙锁：等待 busy_timeout 后明确失败，释放锁后可恢复写入")
    @Timeout(20)
    void busyDatabaseFailsExplicitlyAndRecovers() throws Exception {
        try (Database database = TempDb.freshDatabase(temp)) {
            TradeMasterDataRepository repository = new TradeMasterDataRepository(database.connections());
            String url = "jdbc:sqlite:" + database.connections().databaseFile().toAbsolutePath();
            try (Connection blocker = DriverManager.getConnection(url)) {
                blocker.setAutoCommit(false);
                try (PreparedStatement ps = blocker.prepareStatement(
                        "INSERT INTO app_setting(key,value,value_type,updated_at) VALUES(?,?,?,?)")) {
                    ps.setString(1, "test.lock");
                    ps.setString(2, "held");
                    ps.setString(3, "STRING");
                    ps.setString(4, Formatters.toDb(Formatters.now()));
                    ps.executeUpdate();
                }

                DbException failure = assertThrows(DbException.class,
                        () -> repository.insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE")));
                assertTrue(failure.getMessage().toLowerCase(java.util.Locale.ROOT).contains("locked")
                                || failure.getMessage().contains("busy"),
                        "忙锁失败信息应可识别：" + failure.getMessage());

                blocker.rollback();
            }

            long unitId = repository.insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE"));
            assertTrue(unitId > 0, "释放锁后应恢复写入");
        }
    }
}
