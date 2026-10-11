package com.billing.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.domain.Account;
import com.billing.domain.AccountType;
import com.billing.domain.CategoryType;
import com.billing.domain.Money;
import com.billing.support.TempDb;
import com.billing.ui.control.DateInput;
import com.billing.ui.viewmodel.TxnEditViewModel;
import java.nio.file.Path;
import java.time.LocalDate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 防呆规则的界面层测试（阶段 14）。
 *
 * <p>这里只放"必须在界面层验证"的规则：G-42（未保存修改离开提示）与 G-48（日期输入）。
 * 其余 G-xx / E-xx 的落地位置见 docs/SAFETY_TRACE.md——那张表里每一条都指向具体的测试或人工验证记录。
 */
class SafetyRulesUiTest {

    @TempDir
    Path temp;

    private AppPaths paths;
    private Database database;
    private AppServices services;
    private long bankId;
    private long foodId;

    @BeforeEach
    void setUp() {
        paths = TempDb.paths(temp);
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        services = AppServices.create(database, paths, AppVersion.VERSION);
        // 用余额充足的账户：现金余额为 0，任何支出都会触发"余额转负"确认，
        // 那是另一个规则的用例（G-17），不该混进 G-42 的用例里
        bankId = services.accounts().insert(Account.create("银行卡", AccountType.BANK_CARD,
                Money.parse("5000")));
        foodId = services.categoryService().resolveByName("买菜", CategoryType.EXPENSE)
                .orElseThrow().id();
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    // ================= G-42：未保存修改离开提示 =================

    @Test
    @DisplayName("G-42：刚打开的空白表单不算「有未保存修改」")
    void freshFormIsNotDirty() {
        TxnEditViewModel viewModel = editViewModel();
        viewModel.startCreate();

        assertFalse(viewModel.hasUnsavedChanges(),
                "什么都没填就切页不该被拦下问「要放弃修改吗」");
    }

    @Test
    @DisplayName("G-42：填了内容才算有未保存修改")
    void fillingTheFormMakesItDirty() {
        TxnEditViewModel viewModel = editViewModel();
        viewModel.startCreate();

        viewModel.amountProperty().set(Money.parse("68"));

        assertTrue(viewModel.hasUnsavedChanges(), "填了金额就该被拦下问一句");
    }

    @Test
    @DisplayName("G-42：改回原样不算有修改（手滑改一下又改回来不该被拦下）")
    void changingBackIsNotDirty() {
        TxnEditViewModel viewModel = editViewModel();
        viewModel.startCreate();
        viewModel.amountProperty().set(Money.parse("68"));
        viewModel.amountProperty().set(null);

        assertFalse(viewModel.hasUnsavedChanges(),
                "与打开时完全一致就该放行——否则每次切页都要多点一次「取消」");
    }

    @Test
    @DisplayName("G-42：保存成功后不再算有未保存修改")
    void savedFormIsNotDirty() {
        TxnEditViewModel viewModel = editViewModel();
        viewModel.startCreate();
        viewModel.amountProperty().set(Money.parse("68"));
        viewModel.accountProperty().set(services.accounts().findById(bankId).orElseThrow());
        viewModel.categoryProperty().set(services.categories().findById(foodId).orElseThrow());

        assertTrue(viewModel.save().isSaved(), "这笔应当能存下来");
        assertFalse(viewModel.hasUnsavedChanges(), "保存之后再切页不该再拦一次");
    }

    @Test
    @DisplayName("G-42：修改既有账单时，改一个字段就算有未保存修改")
    void editingExistingTxnIsDirtyAfterChange() {
        TxnEditViewModel creator = editViewModel();
        creator.startCreate();
        creator.amountProperty().set(Money.parse("68"));
        creator.accountProperty().set(services.accounts().findById(bankId).orElseThrow());
        creator.categoryProperty().set(services.categories().findById(foodId).orElseThrow());
        long txnId = creator.save().txnId();

        TxnEditViewModel editor = editViewModel();
        editor.loadForEdit(txnId);
        assertFalse(editor.hasUnsavedChanges(), "刚载入还没改，不该算脏");

        editor.remarkProperty().set("改个备注");

        assertTrue(editor.hasUnsavedChanges());
    }

    // ================= G-48：日期输入 =================

    @Test
    @DisplayName("G-48：日期框不会把非法输入静默换成旧值")
    void invalidDateDoesNotSilentlyKeepOldValue() {
        DateInput.Result result = DateInput.parse("2026-02-30");

        assertFalse(result.isOk());
        assertEquals(null, result.value(),
                "非法时必须是「没有值」（让保存被拦住），绝不能是上一次的日期");
        assertTrue(result.error().contains("不存在"), result.error());
    }

    @Test
    @DisplayName("G-48：合法日期照常解析，且与账单里的日期口径一致")
    void validDateParsesToLocalDate() {
        assertEquals(LocalDate.of(2026, 9, 15), DateInput.parse("2026-09-15").value());
        assertEquals("2026-09-15", DateInput.format(LocalDate.of(2026, 9, 15)));
    }

    private TxnEditViewModel editViewModel() {
        return new TxnEditViewModel(services.transactionService(), services.accountService(),
                services.categoryService(), services.memberService());
    }
}
