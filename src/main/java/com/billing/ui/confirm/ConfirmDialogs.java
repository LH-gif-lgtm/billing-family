package com.billing.ui.confirm;

import com.billing.ui.ToastCenter;
import java.util.function.Function;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.stage.Window;

/**
 * 危险操作的确认对话框（G-31 / §41）。
 *
 * <p>两条硬性要求：
 * <ol>
 *   <li><b>文案必须具体</b>：不是"确认是否执行该操作？"，而是
 *       "是否作废这笔 ¥68 的「买菜」账单？（作废后不计入统计，可在账单列表中找回）"——
 *       用户在不看上下文的情况下也知道自己在确认什么；</li>
 *   <li><b>默认焦点不在危险按钮上</b>：默认按钮是"取消"，避免习惯性回车造成误操作。</li>
 * </ol>
 */
public final class ConfirmDialogs {

    private ConfirmDialogs() {
    }

    /**
     * 危险操作确认。
     *
     * @param title       标题（如"作废账单"）
     * @param question    具体问题（含金额、名称等关键信息）
     * @param consequence 后果说明（用户据此判断要不要继续）
     * @param confirmText 确认按钮文案（用动词，如"作废"、"停用"）
     * @return 用户是否确认
     */
    /**
     * 危险操作确认（G-43）：确认按钮用危险色，且<b>回车不会命中它</b>。
     *
     * <p>回车默认命中"确认"是这类对话框最典型的误操作来源：用户习惯了"回车 = 继续"，
     * 于是作废 / 恢复 / 清理这些不可逆动作被顺手确认掉。因此这里把默认按钮与初始焦点
     * 都交给"取消"——想执行危险动作必须<b>显式地点它</b>或用 Tab 移过去。
     *
     * @param question    具体问题（含金额、名称等关键信息）
     * @param consequence 后果说明（用户据此判断要不要继续）
     * @param confirmText 确认按钮文案（用动词，如"作废"、"停用"）
     * @return 用户是否确认
     */
    public static boolean confirmDangerous(Window owner, String title, String question,
                                           String consequence, String confirmText) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        if (owner != null) {
            alert.initOwner(owner);
        }
        alert.setTitle(title);
        alert.setHeaderText(question);
        javafx.scene.control.Label detail = new javafx.scene.control.Label(consequence);
        detail.setWrapText(true);
        detail.setPrefWidth(600);
        detail.setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE);
        detail.getStyleClass().add("dialog-detail");
        alert.getDialogPane().setContent(detail);

        ButtonType confirm = new ButtonType(confirmText, ButtonBar.ButtonData.OK_DONE);
        ButtonType cancel = new ButtonType("取消", ButtonBar.ButtonData.CANCEL_CLOSE);
        alert.getButtonTypes().setAll(confirm, cancel);
        com.billing.ui.shell.ThemeManager.applyDialogSize(alert.getDialogPane(), 700, 260);

        // lookupButton 返回的是 Node，需要转成 Button 才能设置默认按钮
        if (alert.getDialogPane().lookupButton(confirm) instanceof javafx.scene.control.Button confirmButton) {
            confirmButton.getStyleClass().add("danger-button");
            confirmButton.setPrefWidth(112);
            confirmButton.setMinWidth(112);
            // 关键的一行：把"回车默认命中"从确认按钮上摘掉
            confirmButton.setDefaultButton(false);
        }
        if (alert.getDialogPane().lookupButton(cancel) instanceof javafx.scene.control.Button cancelButton) {
            cancelButton.setPrefWidth(90);
            cancelButton.setMinWidth(90);
            cancelButton.setDefaultButton(true);
            // 焦点也放在取消上（键盘用户按回车即安全退出）
            javafx.application.Platform.runLater(cancelButton::requestFocus);
        }
        return alert.showAndWait().filter(button -> button == confirm).isPresent();
    }

    /** 用默认动词"确认"的简化入口。 */
    public static boolean confirmDangerous(Window owner, String title, String question,
                                           String consequence) {
        return confirmDangerous(owner, title, question, consequence, "确认");
    }

    /** 普通确认（非危险操作，例如"启用账户"），默认按钮是"确定"。 */
    public static boolean confirm(Window owner, String title, String question, String detail) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        if (owner != null) {
            alert.initOwner(owner);
        }
        alert.setTitle(title);
        alert.setHeaderText(question);
        alert.setContentText(detail);
        com.billing.ui.shell.ThemeManager.applyDialogSize(alert.getDialogPane(), 640, 220);
        return alert.showAndWait()
                .filter(button -> button.getButtonData() == ButtonBar.ButtonData.OK_DONE)
                .isPresent();
    }

    /**
     * 单行文本输入（用于"新增分类""改名"这类只需一个字段的场景）。
     *
     * @param validator 校验函数：返回错误文案表示不通过；返回空表示通过（界面不关闭，继续编辑）
     */
    public static java.util.Optional<String> promptText(Window owner, String title, String question,
                                                       String defaultValue,
                                                       Function<String, java.util.Optional<String>> validator,
                                                       String confirmText) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        if (owner != null) {
            alert.initOwner(owner);
        }
        alert.setTitle(title);
        alert.setHeaderText(question);
        javafx.scene.control.TextField field = new javafx.scene.control.TextField(
                defaultValue == null ? "" : defaultValue);
        field.setPrefWidth(360);
        alert.getDialogPane().setContent(field);
        com.billing.ui.shell.ThemeManager.applyDialogSize(alert.getDialogPane(), 640, 240);

        ButtonType confirm = new ButtonType(confirmText, ButtonBar.ButtonData.OK_DONE);
        alert.getButtonTypes().setAll(confirm, new ButtonType("取消", ButtonBar.ButtonData.CANCEL_CLOSE));
        javafx.application.Platform.runLater(field::requestFocus);

        while (true) {
            var chosen = alert.showAndWait();
            if (chosen.isEmpty() || chosen.get() != confirm) {
                return java.util.Optional.empty();
            }
            var error = validator.apply(field.getText());
            if (error.isEmpty()) {
                return java.util.Optional.of(field.getText().strip());
            }
            ToastCenter.show(error.get());
        }
    }
}
