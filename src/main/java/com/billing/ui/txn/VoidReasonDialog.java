package com.billing.ui.txn;

import java.util.List;
import java.util.Optional;
import javafx.geometry.Insets;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/**
 * 作废原因对话框（G-21 / BR-309）。
 *
 * <p>为什么必须填原因：作废会让一笔金额从统计中消失。半年后回头看"这笔为什么不算"，
 * 原因栏是唯一能回答这个问题的东西。因此界面提供常用候选（减少打字），但**不允许为空**。
 *
 * <p>文案具体化（§41）：标题写明是哪一笔、多少钱，而不是笼统的"确认作废吗？"。
 */
public final class VoidReasonDialog extends Dialog<String> {

    /** 常用原因候选：覆盖家庭记账里绝大多数作废场景。 */
    public static final List<String> SUGGESTIONS = List.of(
            "记错了（金额或分类不对）",
            "重复记账",
            "操作失误（点错了）",
            "测试数据",
            "其他原因");

    public VoidReasonDialog(Window owner, int count, String amountText) {
        if (owner != null) {
            initOwner(owner);
        }
        boolean batch = count > 1;
        setTitle("作废账单");
        setHeaderText(batch
                ? String.format("作废所选的 %d 笔账单（合计 %s）", count, amountText)
                : "作废这笔 " + amountText + " 的账单");

        ComboBox<String> suggestionBox = new ComboBox<>();
        suggestionBox.getItems().setAll(SUGGESTIONS);
        suggestionBox.setValue(SUGGESTIONS.get(0));
        suggestionBox.setPrefWidth(260);

        TextField detailField = new TextField();
        detailField.setPromptText("补充说明（可选）");
        detailField.setPrefWidth(260);

        Label note = new Label("作废后这笔账单不计入余额与统计，但仍可被找回（筛选「已作废」）。"
                + (batch ? "\n批量作废前会自动生成一次数据快照，误操作后可以恢复。" : ""));
        note.setWrapText(true);
        note.setMaxWidth(420);
        note.getStyleClass().add("hint-label");

        VBox content = new VBox(10, suggestionBox, detailField, note);
        content.setPadding(new Insets(10));
        getDialogPane().setContent(content);
        com.billing.ui.shell.ThemeManager.applyDialogSize(getDialogPane(), 620, 300);

        ButtonType confirm = new ButtonType("作废", ButtonBar.ButtonData.OK_DONE);
        getDialogPane().getButtonTypes().setAll(confirm,
                new ButtonType("取消", ButtonBar.ButtonData.CANCEL_CLOSE));

        setResultConverter(button -> {
            if (button != confirm) {
                return null;
            }
            String reason = suggestionBox.getValue();
            String detail = detailField.getText() == null ? "" : detailField.getText().strip();
            if (detail.isEmpty()) {
                return reason;
            }
            // 候选 + 补充说明一起记录，便于日后回看时理解当时的原因
            return reason.startsWith("其他原因") ? detail : reason + "：" + detail;
        });
    }

    /** 作废原因（供测试断言非空）。 */
    public static Optional<String> normalize(String reason) {
        return reason == null || reason.isBlank() ? Optional.empty() : Optional.of(reason.strip());
    }
}
