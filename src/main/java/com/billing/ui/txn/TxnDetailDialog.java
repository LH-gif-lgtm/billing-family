package com.billing.ui.txn;

import com.billing.domain.AuditLog;
import com.billing.domain.Txn;
import com.billing.domain.TxnView;
import com.billing.infra.Formatters;
import com.billing.service.TransactionService;
import com.billing.service.FamilyFinanceService;
import com.billing.security.SecuritySession;
import java.util.List;
import com.billing.ui.control.EmptyState;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Insets;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/**
 * 账单详情（P-05）：全字段 + 修改/作废轨迹。
 *
 * <p>轨迹来自审计表（不是另建一张"变更历史表"）：审计记录与业务写入在同一事务里落库，
 * 因此它天然是可信的、且不会出现"业务表改了但历史表没写"的情况。
 */
public final class TxnDetailDialog extends Dialog<Void> {

    private final FamilyFinanceService familyFinance;
    private final SecuritySession session;
    private final long txnId;

    public TxnDetailDialog(Window owner, TransactionService transactionService, long txnId) {
        this(owner, transactionService, null, null, txnId);
    }

    public TxnDetailDialog(Window owner, TransactionService transactionService,
            FamilyFinanceService familyFinance, SecuritySession session, long txnId) {
        this.familyFinance = familyFinance;
        this.session = session;
        this.txnId = txnId;
        if (owner != null) {
            initOwner(owner);
        }
        TxnView view = familyFinance == null ? transactionService.detail(txnId)
                : familyFinance.transaction(session.requireCurrent(), txnId);
        Txn txn = view.txn();

        setTitle("账单详情");
        setHeaderText(String.format("%s · %s", txn.txnTime() == null ? "" : txn.txnTime().toString(),
                txn.txnType().label()));

        GridPane grid = new GridPane();
        grid.setHgap(14);
        grid.setVgap(8);
        grid.setPadding(new Insets(8));
        int row = 0;
        row = addRow(grid, row, "金额", txn.amountMinor().format());
        row = addRow(grid, row, "时间", txn.txnTime() == null ? "" : Formatters.toDb(txn.txnTime()));
        row = addRow(grid, row, "类型", txn.txnType().label());
        row = addRow(grid, row, "分类", view.categoryPath().isEmpty() ? "—" : view.categoryPath());
        row = addRow(grid, row, "账户", view.accountPath());
        row = addRow(grid, row, "成员", view.memberNameOrUnspecified());
        row = addRow(grid, row, "备注", txn.remark() == null ? "—" : txn.remark());
        row = addRow(grid, row, "状态", txn.status().label());
        row = addRow(grid, row, "来源", txn.source().label());
        if (txn.isVoid()) {
            row = addRow(grid, row, "作废原因", txn.voidReason() == null ? "—" : txn.voidReason());
            row = addRow(grid, row, "作废时间", txn.voidedAt() == null ? "" : Formatters.toDb(txn.voidedAt()));
        }
        addRow(grid, row, "录入 / 更新",
                String.format("%s / %s", Formatters.toDb(txn.createdAt()), Formatters.toDb(txn.updatedAt())));

        List<AuditLog> history = transactionService.history(txnId);
        TableView<AuditLog> historyTable = new TableView<>();
        TableColumn<AuditLog, String> colTime = new TableColumn<>("时间");
        colTime.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                Formatters.toDb(data.getValue().eventTime())));
        colTime.setPrefWidth(150);
        TableColumn<AuditLog, String> colAction = new TableColumn<>("动作");
        colAction.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                data.getValue().action().label()));
        colAction.setPrefWidth(120);
        TableColumn<AuditLog, String> colResult = new TableColumn<>("结果");
        colResult.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                data.getValue().result().label()));
        colResult.setPrefWidth(70);
        TableColumn<AuditLog, String> colNote = new TableColumn<>("说明");
        colNote.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                data.getValue().message() == null ? "" : data.getValue().message()));
        colNote.setPrefWidth(220);
        historyTable.getColumns().setAll(List.of(colTime, colAction, colResult, colNote));
        historyTable.getItems().setAll(history);
        historyTable.setPlaceholder(EmptyState.forTable("txn", "还没有变更记录",
                "这笔账单从记下到现在没有被修改或作废过。"));
        historyTable.setPrefHeight(150);

        Label historyTitle = new Label("修改轨迹（" + history.size() + " 条）");
        historyTitle.getStyleClass().add("section-title");

        VBox content = new VBox(10, grid, historyTitle, historyTable);
        content.setPadding(new Insets(6));
        getDialogPane().setContent(content);
        com.billing.ui.shell.ThemeManager.applyDialogSize(getDialogPane(), 760, 480);
        getDialogPane().getButtonTypes().setAll(new ButtonType("关闭", ButtonBar.ButtonData.CANCEL_CLOSE));

        if (session != null) {
            // 身份切换/退出，或本进程内 grant/revoke 后，详情窗口必须立即关闭：
            // 详情持有的是一份已授权的金额/备注快照，不能继续留在屏幕上。
            AutoCloseable clearGuard = session.onClearSensitiveState(
                    () -> Platform.runLater(this::close));
            AutoCloseable permissionGuard = session.onPermissionChanged(
                    () -> Platform.runLater(this::close));
            setOnHidden(event -> {
                closeQuietly(clearGuard);
                closeQuietly(permissionGuard);
            });
            setOnShown(event -> {
                var window = getDialogPane().getScene() == null
                        ? null : getDialogPane().getScene().getWindow();
                if (window != null) {
                    window.focusedProperty().addListener((observable, old, focused) -> {
                        if (focused) {
                            revalidateAccess();
                        }
                    });
                }
            });
        }
    }

    /** 外部数据库修改/撤销后重新获得焦点时，必须再次确认当前身份仍可读这笔账单。 */
    private void revalidateAccess() {
        if (familyFinance == null || session == null) {
            return;
        }
        try {
            familyFinance.transaction(session.requireCurrent(), txnId);
        } catch (RuntimeException deniedOrUnavailable) {
            close();
        }
    }

    private static void closeQuietly(AutoCloseable guard) {
        try {
            guard.close();
        } catch (Exception ignored) {
            // 监听器随窗口关闭失效；取消失败不影响数据安全。
        }
    }

    private int addRow(GridPane grid, int row, String label, String value) {
        Label name = new Label(label);
        name.getStyleClass().add("hint-label");
        Label text = new Label(value == null || value.isBlank() ? "—" : value);
        text.setWrapText(true);
        text.setMaxWidth(420);
        grid.add(name, 0, row);
        grid.add(text, 1, row);
        return row + 1;
    }
}
