package com.billing.ui.account;

import com.billing.domain.Account;
import com.billing.domain.AccountType;
import com.billing.domain.DataVisibility;
import com.billing.domain.Money;
import com.billing.service.AccountService;
import com.billing.ui.control.MoneyField;
import javafx.geometry.Insets;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.stage.Window;

/**
 * 新增/编辑账户对话框。
 *
 * <p>三条刻意的设计：
 * <ol>
 *   <li><b>编辑时不显示"余额"</b>：余额只能由流水与「余额调整」改变（BR-403）。让它不可见而不是只读，
 *       是为了不给用户"这里本来可以改"的暗示；</li>
 *   <li><b>初始余额只在新建时可填</b>：账户一旦有账单，改初始余额会让历史统计失去解释（BR-405），
 *       因此编辑界面不提供这个入口；</li>
 *   <li>返回值区分"新建命令"与"修改命令"，由调用方决定调用哪个服务方法——
 *       对话框自己不调用服务，因此它无法绕过服务层的校验。</li>
 * </ol>
 */
public final class AccountEditDialog extends Dialog<AccountEditDialog.Result> {

    /** 对话框结果：新建或修改二选一。 */
    public record Result(AccountService.CreateCommand create, AccountService.UpdateCommand update,
                         String name) {
    }

    private final TextField nameField = new TextField();
    private final ComboBox<AccountType> typeBox = new ComboBox<>();
    private final ComboBox<DataVisibility> visibilityBox = new ComboBox<>();
    private final MoneyField initialBalanceField = new MoneyField();
    private final TextField remarkField = new TextField();
    private final TextField sortOrderField = new TextField("0");
    private final boolean creating;

    public AccountEditDialog(Window owner, Account existing) {
        this.creating = existing == null;
        if (owner != null) {
            initOwner(owner);
        }
        setTitle(creating ? "新增账户" : "编辑账户");
        setHeaderText(creating ? "新建一个资金账户（现金、银行卡、微信、支付宝等）" : "修改账户信息");

        typeBox.getItems().setAll(AccountType.values());
        typeBox.setValue(creating ? AccountType.CASH : existing.type());
        visibilityBox.getItems().setAll(DataVisibility.FAMILY, DataVisibility.PRIVATE);
        visibilityBox.setValue(DataVisibility.PRIVATE);
        visibilityBox.setConverter(new javafx.util.StringConverter<>() {
            @Override
            public String toString(DataVisibility value) {
                return value == DataVisibility.FAMILY ? "家庭可见（家庭成员可查看）" : "仅自己可见（默认）";
            }

            @Override
            public DataVisibility fromString(String text) {
                return DataVisibility.PRIVATE;
            }
        });
        visibilityBox.setPrefWidth(260);
        initialBalanceField.setPrefWidth(180);
        initialBalanceField.setMoney(creating ? Money.ZERO : existing.initialBalanceMinor());
        initialBalanceField.setDisable(!creating);
        nameField.setPrefWidth(220);
        remarkField.setPrefWidth(220);
        sortOrderField.setPrefWidth(80);

        if (!creating) {
            nameField.setText(existing.name());
            remarkField.setText(existing.remark() == null ? "" : existing.remark());
            sortOrderField.setText(String.valueOf(existing.sortOrder()));
        }

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(14));
        int row = 0;
        grid.addRow(row++, new Label("账户名称"), nameField);
        grid.addRow(row++, new Label("账户类型"), typeBox);
        if (creating) {
            grid.addRow(row++, new Label("可见范围"), visibilityBox);
            Label privacy = new Label("默认仅自己可见。家庭账户需明确选择「家庭可见」，"
                    + "创建后仅管理员或本人可在家庭中心调整。");
            privacy.getStyleClass().add("hint-label");
            privacy.setWrapText(true);
            privacy.setMaxWidth(360);
            grid.add(privacy, 0, row++, 2, 1);
        }
        grid.addRow(row++, new Label("初始余额"), initialBalanceField);
        grid.addRow(row++, new Label("备注"), remarkField);
        grid.addRow(row++, new Label("排序"), sortOrderField);
        if (!creating) {
            Label note = new Label("初始余额不可修改；要修正金额请用「余额调整」。");
            note.getStyleClass().add("hint-label");
            note.setWrapText(true);
            grid.add(note, 0, row, 2, 1);
        }
        getDialogPane().setContent(grid);

        ButtonType save = new ButtonType(creating ? "创建" : "保存", ButtonBar.ButtonData.OK_DONE);
        getDialogPane().getButtonTypes().setAll(save,
                new ButtonType("取消", ButtonBar.ButtonData.CANCEL_CLOSE));
        com.billing.ui.shell.ThemeManager.applyDialogSize(getDialogPane(), 620, 300);

        setResultConverter(button -> {
            if (button != save) {
                return null;
            }
            String name = nameField.getText();
            String remark = blankToNull(remarkField.getText());
            if (creating) {
                return new Result(new AccountService.CreateCommand(name, typeBox.getValue(),
                        initialBalanceField.getMoney(), remark), null, name);
            }
            return new Result(null, new AccountService.UpdateCommand(existing.id(), name,
                    typeBox.getValue(), parseSortOrder(), remark), name);
        });
    }

    /** 新建账户时用户明确选择的可见范围；编辑模式不改变可见性（由家庭中心负责）。 */
    public DataVisibility selectedVisibility() {
        DataVisibility value = visibilityBox.getValue();
        return value == null ? DataVisibility.PRIVATE : value;
    }

    private int parseSortOrder() {        try {
            return Integer.parseInt(sortOrderField.getText().strip());
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
