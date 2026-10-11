package com.billing.ui.member;

import com.billing.app.AppContext;
import com.billing.ui.PageController;
import com.billing.ui.ToastCenter;
import com.billing.ui.control.EmptyState;
import com.billing.ui.UiErrors;
import com.billing.ui.confirm.ConfirmDialogs;
import com.billing.ui.viewmodel.MemberViewModel;
import java.util.Optional;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/**
 * 家庭成员页控制器（P-12）。
 *
 * <p>默认成员是新记账表单的预选项，因此"停用默认成员"在界面上就是不可点的，
 * 并给出原因（先把默认成员换成别人）——把规则前置到可点击性上，比点击后弹错误更省事。
 */
public class MembersController implements PageController {

    @FXML private VBox loadingOverlay;
    @FXML private Label summaryLabel;
    @FXML private TableView<MemberViewModel.MemberRow> memberTable;
    @FXML private TableColumn<MemberViewModel.MemberRow, String> colMemberName;
    @FXML private TableColumn<MemberViewModel.MemberRow, String> colMemberStatus;
    @FXML private TableColumn<MemberViewModel.MemberRow, String> colMemberDefault;
    @FXML private TableColumn<MemberViewModel.MemberRow, String> colMemberCount;
    @FXML private TableColumn<MemberViewModel.MemberRow, String> colMemberRemark;
    @FXML private Button btnAddMember;
    @FXML private Button btnRename;
    @FXML private Button btnSetDefault;
    @FXML private Button btnDeactivate;
    @FXML private Button btnActivate;

    private final BooleanProperty loading = new SimpleBooleanProperty(false);
    private MemberViewModel viewModel;

    @FXML
    private void initialize() {
        viewModel = new MemberViewModel(AppContext.current().services().memberService());

        memberTable.setItems(viewModel.members());
        colMemberName.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().name()));
        colMemberStatus.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().statusLabel()));
        colMemberDefault.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().badges()));
        colMemberCount.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                data.getValue().transactionCount() == 0 ? "—"
                        : data.getValue().transactionCount() + " 笔"));
        colMemberRemark.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                data.getValue().remark() == null ? "" : data.getValue().remark()));
        memberTable.setPlaceholder(EmptyState.forTable("member", "还没有成员",
                "成员用来区分谁花的钱。至少保留一位（新记账默认选他）。"));

        summaryLabel.textProperty().bind(viewModel.summaryTextProperty());
        loadingOverlay.visibleProperty().bind(loading);
        loadingOverlay.managedProperty().bind(loading);

        btnAddMember.setOnAction(event -> addMember());
        btnRename.setOnAction(event -> renameSelected());
        btnSetDefault.setOnAction(event -> setDefaultSelected());
        btnDeactivate.setOnAction(event -> deactivateSelected());
        btnActivate.setOnAction(event -> activateSelected());

        var selection = memberTable.getSelectionModel().selectedItemProperty();
        btnRename.disableProperty().bind(selection.isNull());
        btnSetDefault.disableProperty().bind(Bindings.createBooleanBinding(
                () -> selected() == null || selected().isDefault(), selection));
        btnDeactivate.disableProperty().bind(Bindings.createBooleanBinding(
                () -> selected() == null || !selected().canDeactivate(), selection));
        btnActivate.disableProperty().bind(Bindings.createBooleanBinding(
                () -> selected() == null || selected().active(), selection));
    }

    @Override
    public void onShow() {
        loading.set(true);
        try {
            viewModel.reload();
        } catch (RuntimeException e) {
            UiErrors.show(window(), e);
        } finally {
            loading.set(false);
        }
    }

    private MemberViewModel.MemberRow selected() {
        return memberTable.getSelectionModel().getSelectedItem();
    }

    private void addMember() {
        Optional<String> name = ConfirmDialogs.promptText(window(), "新增成员",
                "成员名称（例如：爸爸、妈妈、我）", "",
                input -> input == null || input.isBlank()
                        ? Optional.of("请填写成员名称") : Optional.empty(), "创建");
        name.ifPresent(value -> runAction(() -> viewModel.create(value, null)));
    }

    private void renameSelected() {
        MemberViewModel.MemberRow row = selected();
        if (row == null) {
            return;
        }
        Optional<String> name = ConfirmDialogs.promptText(window(), "改名",
                "把「" + row.name() + "」改名为", row.name(),
                input -> input == null || input.isBlank()
                        ? Optional.of("请填写成员名称") : Optional.empty(), "保存");
        name.ifPresent(value -> runAction(() -> viewModel.rename(row.id(), value, row.remark())));
    }

    private void setDefaultSelected() {
        MemberViewModel.MemberRow row = selected();
        if (row == null) {
            return;
        }
        runAction(() -> viewModel.setDefault(row.id()));
    }

    private void deactivateSelected() {
        MemberViewModel.MemberRow row = selected();
        if (row == null) {
            return;
        }
        if (ConfirmDialogs.confirmDangerous(window(), "停用成员",
                String.format("是否停用成员「%s」？", row.name()),
                "停用后不能再用于新记账；已有账单与成员统计保持不变。", "停用")) {
            runAction(() -> viewModel.deactivate(row.id()));
        }
    }

    private void activateSelected() {
        MemberViewModel.MemberRow row = selected();
        if (row == null) {
            return;
        }
        runAction(() -> viewModel.activate(row.id()));
    }

    private void runAction(java.util.function.Supplier<String> action) {
        try {
            ToastCenter.show(action.get());
            onShow();
        } catch (RuntimeException e) {
            UiErrors.show(window(), e);
        }
    }

    private Window window() {
        return memberTable.getScene() == null ? null : memberTable.getScene().getWindow();
    }
}
