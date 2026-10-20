package com.billing.ui.txn;

import com.billing.app.AppContext;
import com.billing.app.AppServices;
import com.billing.domain.Account;
import com.billing.domain.Category;
import com.billing.domain.Member;
import com.billing.domain.Money;
import com.billing.domain.TxnType;
import com.billing.infra.ValidationException;
import com.billing.service.SaveOutcome;
import com.billing.ui.PageController;
import com.billing.ui.confirm.ConfirmDialogs;
import com.billing.ui.security.MemberLoginDialog;
import com.billing.ui.ToastCenter;
import com.billing.ui.UiErrors;
import com.billing.ui.viewmodel.TxnEditViewModel;
import java.util.List;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import com.billing.ui.control.DateField;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import javafx.util.StringConverter;

/**
 * 「记一笔」/「修改账单」控制器（P-03 / P-06）。
 *
 * <p>最关键的一处实现细节：<b>保存过程中的防重复</b>。按钮在保存期间被禁用（G-08），
 * 而即使界面守卫被绕过（键盘回车、快速双击），Service 的幂等令牌也会拦住第二笔（G-07）。
 * 界面守卫负责"不让用户困惑"，Service 守卫负责"数据不被写错"——两层都要有。
 */
public class TxnEditController implements PageController {

    private static final String SUBMITTING_TEXT = "保存中…";

    @FXML private VBox loadingOverlay;
    @FXML private Label titleLabel;
    @FXML private Label contextHintLabel;
    @FXML private Label categoryLabel;
    @FXML private Label targetAccountLabel;
    @FXML private javafx.scene.layout.VBox recentBox;
    @FXML private HBox typeBox;
    @FXML private com.billing.ui.control.MoneyField amountField;
    @FXML private ComboBox<Category> categoryBox;
    @FXML private ComboBox<Account> accountBox;
    @FXML private ComboBox<Account> targetAccountBox;
    @FXML private ComboBox<Member> memberBox;
    @FXML private DateField datePicker;
    @FXML private TextField timeField;
    @FXML private TextArea remarkArea;
    @FXML private Label hintLabel;
    @FXML private Label timePreviewLabel;
    @FXML private Button btnSubmit;
    @FXML private Button btnReset;

    private final BooleanProperty submitting = new SimpleBooleanProperty(false);
    private final ToggleGroup typeGroup = new ToggleGroup();
    private TxnEditViewModel viewModel;

    @FXML
    private void initialize() {
        AppServices services = AppContext.current().services();
        viewModel = new TxnEditViewModel(services.transactionService(), services.accountService(),
                services.categoryService(), services.memberService(), services.familyFinanceService(),
                services.securitySession());

        buildTypeButtons();
        configurePickers();
        bindFields();
        bindButtons();

        loadingOverlay.visibleProperty().bind(submitting);
        loadingOverlay.managedProperty().bind(submitting);
    }

    /**
     * 表单上的「最近使用」快捷项（V2）。
     *
     * <p>点一下就把对应分类 / 账户选进表单，不用打开下拉再找——记账里"选分类"是仅次于输金额的
     * 第二个高频动作，而它 80% 的时候就是那两三个。
     *
     * <p>快捷项是<b>便利</b>，不是<b>唯一入口</b>：下拉框原样保留，因此找不到的分类
     * 仍然可以按老办法选。这一条决定了它不会成为"功能退化"。
     */
    private void installRecentPicks() {
        viewModel.recentCategories().addListener(
                (javafx.collections.ListChangeListener<Category>) change -> renderRecentPicks());
        viewModel.recentAccounts().addListener(
                (javafx.collections.ListChangeListener<Account>) change -> renderRecentPicks());
        renderRecentPicks();
    }

    private void renderRecentPicks() {
        recentBox.getChildren().clear();

        List<Category> categories = viewModel.recentCategories();
        if (!categories.isEmpty()) {
            HBox row = new HBox(8);
            row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            row.getChildren().add(recentCaption("常用分类"));
            for (Category category : categories) {
                row.getChildren().add(recentChip(categoryLabel(category),
                        () -> viewModel.categoryProperty().set(category)));
            }
            recentBox.getChildren().add(row);
        }

        List<Account> accounts = viewModel.recentAccounts();
        if (!accounts.isEmpty()) {
            HBox row = new HBox(8);
            row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            row.getChildren().add(recentCaption("常用账户"));
            for (Account account : accounts) {
                row.getChildren().add(recentChip(account.name(),
                        () -> viewModel.accountProperty().set(account)));
            }
            recentBox.getChildren().add(row);
        }

        // 一条快捷项都没有时整块不占位（例如刚装好的空账本）
        recentBox.setVisible(!recentBox.getChildren().isEmpty());
        recentBox.setManaged(recentBox.isVisible());
    }

    private Label recentCaption(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("field-label");
        return label;
    }

    private Button recentChip(String text, Runnable action) {
        Button chip = new Button(text);
        chip.getStyleClass().add("recent-chip");
        chip.setOnAction(event -> action.run());
        return chip;
    }

    private String categoryLabel(Category category) {
        return category.icon() == null || category.icon().isBlank()
                ? category.name() : category.icon() + " " + category.name();
    }

    /**
     * 离开「记一笔」前先问一句（G-42）：填了一半的账单被切页丢掉是最让人恼火的一种数据丢失。
     *
     * <p>默认焦点在「继续编辑」上——"放弃"是危险方向，不该是回车默认命中项（与 G-43 同一原则）。
     */
    @Override
    public boolean canLeave() {
        if (!viewModel.hasUnsavedChanges()) {
            return true;
        }
        boolean discard = ConfirmDialogs.confirmDangerous(window(), "有未保存的修改",
                "这笔账单还没有保存，离开会丢弃已填写的内容。",
                "要继续编辑请点「取消」；确实要放弃这笔账单请点「放弃修改」。", "放弃修改");
        return discard;
    }

    @Override
    public void onShow() {
        viewModel.reloadPickers();
        if (!viewModel.editingProperty().get()) {
            viewModel.startCreate();
        }
        // 同步分段控件与金额框。
        // 金额框现在有 money → text 的反向同步（见 MoneyField），因此这里不必也不该强行覆盖：
        // startCreate() 会把金额置空，输入框跟着清空；用户正在填的内容则由"值相同就不打断"那条规则保护。
        syncTypeButtons();
        refreshHint();
    }

    /** 供账单列表页复用：打开表单并载入指定账单用于修改。 */
    public void editExisting(long txnId) {
        viewModel.reloadPickers();
        viewModel.loadForEdit(txnId);
        syncControlsFromViewModel();
        refreshHint();
    }

    private void buildTypeButtons() {
        for (TxnType type : TxnType.values()) {
            ToggleButton button = new ToggleButton(type.label());
            button.getStyleClass().add("segment-button");
            button.setToggleGroup(typeGroup);
            button.setUserData(type);
            button.setOnAction(event -> viewModel.typeProperty().set(type));
            typeBox.getChildren().add(button);
        }
        typeGroup.selectedToggleProperty().addListener((observable, old, now) -> {
            if (now != null) {
                viewModel.typeProperty().set((TxnType) now.getUserData());
            }
        });
        // 初始就要有一个选中项。
        // 不写这一句的话：默认类型是"支出"，而 startCreate() 又把类型设成"支出"——
        // 值没变 → 不触发变更事件 → 三个分段从头到尾都没有一个被选中，
        // 用户看不出这笔会记成收还是支（实测截图确认过）。
        syncTypeButtons();
    }

    private void configurePickers() {
        categoryBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(Category category) {
                if (category == null) {
                    return "";
                }
                return category.icon() == null || category.icon().isBlank()
                        ? category.name() : category.icon() + " " + category.name();
            }

            @Override
            public Category fromString(String text) {
                return null;
            }
        });
        accountBox.setConverter(accountConverter());
        targetAccountBox.setConverter(accountConverter());
        memberBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(Member member) {
                return member == null ? "" : member.name();
            }

            @Override
            public Member fromString(String text) {
                return null;
            }
        });
    }

    private StringConverter<Account> accountConverter() {
        return new StringConverter<>() {
            @Override
            public String toString(Account account) {
                return account == null ? "" : String.format("%s（%s）", account.name(),
                        account.balanceMinor().format());
            }

            @Override
            public Account fromString(String text) {
                return null;
            }
        };
    }

    private void bindFields() {
        titleLabel.textProperty().bind(Bindings.createStringBinding(
                () -> viewModel.titleText(), viewModel.editingProperty()));
        // 按钮文字必须**只由绑定决定**。
        // 曾经的写法是在 submit() 里 btnSubmit.setText("保存中…")——那句话会抛
        // 「A bound value cannot be set」，而它位于 try 之外：异常逃出去，finally 不执行，
        // submitting 永远停在 true → 按钮变灰、加载遮罩不消失、整页卡死、一笔账都记不进去。
        // 正确做法是把"正在保存"也算进绑定的输入，让文字始终可推导。
        btnSubmit.textProperty().bind(Bindings.createStringBinding(
                () -> submitting.get() ? SUBMITTING_TEXT : viewModel.submitText(),
                viewModel.editingProperty(), submitting));

        categoryBox.setItems(viewModel.categories());
        accountBox.setItems(viewModel.accounts());
        targetAccountBox.setItems(viewModel.accounts());
        memberBox.setItems(viewModel.members());
        installRecentPicks();

        amountField.moneyProperty().bindBidirectional(viewModel.amountProperty());
        categoryBox.valueProperty().bindBidirectional(viewModel.categoryProperty());
        accountBox.valueProperty().bindBidirectional(viewModel.accountProperty());
        targetAccountBox.valueProperty().bindBidirectional(viewModel.targetAccountProperty());
        memberBox.valueProperty().bindBidirectional(viewModel.memberProperty());
        datePicker.valueProperty().bindBidirectional(viewModel.dateProperty());
        timeField.textProperty().bindBidirectional(viewModel.timeTextProperty());
        remarkArea.textProperty().bindBidirectional(viewModel.remarkProperty());

        // 转账没有分类；收支没有转入账户（BR-205/206）。
        // V2 补了字段标签，标签必须跟着控件一起隐藏——否则转账模式下会留下一个
        // 写着"分类"却什么都没有的空标签行。
        categoryBox.disableProperty().bind(viewModel.transferProperty());
        categoryBox.visibleProperty().bind(viewModel.transferProperty().not());
        categoryBox.managedProperty().bind(categoryBox.visibleProperty());
        categoryLabel.visibleProperty().bind(categoryBox.visibleProperty());
        categoryLabel.managedProperty().bind(categoryBox.managedProperty());
        targetAccountBox.visibleProperty().bind(viewModel.transferProperty());
        targetAccountBox.managedProperty().bind(viewModel.transferProperty());
        targetAccountLabel.visibleProperty().bind(targetAccountBox.visibleProperty());
        targetAccountLabel.managedProperty().bind(targetAccountBox.managedProperty());

        amountField.focusedProperty().addListener((observable, was, focused) -> refreshHint());
        viewModel.amountProperty().addListener((observable, old, now) -> refreshHint());
        viewModel.typeProperty().addListener((observable, old, now) -> {
            syncTypeButtons();
            refreshHint();
        });
        timeField.textProperty().addListener((observable, old, now) -> refreshHint());
    }

    /**
     * 快捷键 {@code Ctrl+N} 的入口：清空表单开始一笔新账。
     *
     * <p>保留类型、账户与分类的默认值（与点「清空」一致）——重新选一遍账户是最烦人的重复劳动。
     */
    public void startNewTxn() {
        viewModel.startCreate();
        syncControlsFromViewModel();
        refreshHint();
        amountField.requestFocus();
    }

    private void bindButtons() {
        btnSubmit.setOnAction(event -> submit());
        btnSubmit.disableProperty().bind(submitting);
        btnReset.setOnAction(event -> {
            viewModel.startCreate();
            syncControlsFromViewModel();
            refreshHint();
        });
    }

    private void syncControlsFromViewModel() {
        syncTypeButtons();
        amountField.setMoney(viewModel.amountProperty().get());
    }

    private void syncTypeButtons() {
        for (var toggle : typeGroup.getToggles()) {
            if (toggle.getUserData() == viewModel.typeProperty().get()) {
                typeGroup.selectToggle(toggle);
            }
        }
    }

    private void refreshHint() {
        viewModel.incompleteReason().ifPresentOrElse(
                hint -> hintLabel.setText("还需要：" + hint),
                () -> hintLabel.setText(""));
        timePreviewLabel.setText("记账时间：" + viewModel.txnTimeText());
    }

    /** 提交：禁用按钮 → 保存 → 处理"需要确认" → 恢复按钮。 */
    private void submit() {
        if (submitting.get()) {
            return;
        }
        if (!viewModel.editingProperty().get() && !ensureRecentVerification()) {
            hintLabel.setText("已取消身份验证，账单尚未保存。");
            return;
        }
        // 先置位再保存：按钮文字与禁用状态都跟着 submitting 走（见 bindFields）
        submitting.set(true);
        try {
            SaveOutcome outcome = viewModel.save();
            handleOutcome(outcome);
        } catch (ValidationException validation) {
            // 校验失败**不弹模态框**（SAFETY_RULES E-01 的要求就是"拒绝 + 聚焦金额框 + 一句提示"）：
            // 表单就在用户眼前、hintLabel 已经写明缺什么，再弹一个必须点「关闭」的对话框
            // 只是多一次点击；而且 showAndWait 会把界面线程堵在那里，
            // 让"点一下保存"这条最关键的路径无法被自动化测试覆盖（实测过）。
            hintLabel.setText(validation.userMessage());
            amountField.requestFocus();
            ToastCenter.show(validation.userMessage());
        } catch (RuntimeException e) {
            UiErrors.show(window(), e);
        } finally {
            submitting.set(false);
        }
    }

    /**
     * 新账单会同时建立隐私归属记录，因此沿用阶段二的五分钟二次验证规则。
     * 会话过期时先在界面上完成验证并替换会话，避免用户点“保存”后只看到失败提示。
     */
    private boolean ensureRecentVerification() {
        var services = AppContext.current().services();
        var current = services.securitySession().requireCurrent();
        if (!services.authenticationService().needsRecentVerification(current)) {
            return true;
        }
        var verified = MemberLoginDialog.reverify(window(), current);
        if (verified.isEmpty()) {
            return false;
        }
        services.securitySession().adoptReverified(verified.get());
        return true;
    }

    private void handleOutcome(SaveOutcome outcome) {
        if (outcome.isNeedsConfirmation()) {
            boolean confirmed = new SaveConfirmDialog(window(), outcome.warnings()).showAndWait()
                    .orElse(false);
            if (!confirmed) {
                hintLabel.setText("已取消保存，请检查上面的提示后重新保存。");
                return;
            }
            // 确认后沿用同一个令牌再次提交：即使界面守卫被绕过，也不会产生第二笔（G-07）
            handleOutcome(viewModel.saveConfirmed());
            return;
        }
        ToastCenter.show(viewModel.successMessage(outcome));
        viewModel.startCreate();
        syncControlsFromViewModel();
        refreshHint();
    }

    private Window window() {
        return amountField.getScene() == null ? null : amountField.getScene().getWindow();
    }

    /** 供测试使用：把表单填成一笔支出并保存。 */
    void fillAndSubmit(Money amount, Account account, Category category, String remark) {
        viewModel.typeProperty().set(TxnType.EXPENSE);
        viewModel.amountProperty().set(amount);
        viewModel.accountProperty().set(account);
        viewModel.categoryProperty().set(category);
        viewModel.remarkProperty().set(remark);
        submit();
    }
}
