package com.billing.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.support.TempDb;
import com.billing.ui.viewmodel.QueryState;
import com.billing.ui.viewmodel.TxnListViewModel;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 数据库连接关闭后的查询失败状态：必须 ERROR + 清空旧结果，不能保留成功快照。 */
class QueryConnectionFailureTest {

    @TempDir Path temp;

    @Test
    void closedConnectionEntersErrorAndClearsRows() {
        AppPaths paths = TempDb.paths(temp);
        Database database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        AppServices services = AppServices.create(database, paths, AppVersion.VERSION);
        long identity = services.authenticationService().identities().get(0).id();
        services.authenticationService().initializeCredential(
                identity, "PIN", "482913".toCharArray());
        services.securitySession().switchTo(
                services.authenticationService().authenticate(identity, "482913".toCharArray()));
        TxnListViewModel viewModel = new TxnListViewModel(services.transactionService(),
                services.accountService(), services.categoryService(),
                services.memberService(), services.familyFinanceService(),
                services.securitySession());
        viewModel.reload();
        assertEquals(QueryState.EMPTY, viewModel.state());
        database.close();

        assertThrows(RuntimeException.class, viewModel::reload);
        assertEquals(QueryState.ERROR, viewModel.state());
        assertTrue(viewModel.rows().isEmpty(), "连接关闭后不得保留旧行");
        assertEquals(0, viewModel.totalCount());
    }
}
