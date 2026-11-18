package com.billing.ui.security;

import java.util.Arrays;
import java.util.Optional;
import javafx.event.ActionEvent;
import javafx.geometry.Insets;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/** Secure local form for changing the current member's PIN or password. */
public final class CredentialChangeDialog {
    private CredentialChangeDialog() { }

    public static Optional<Request> show(Window owner) {
        Dialog<Request> dialog = new Dialog<>();
        if (owner != null && owner.getScene() != null) dialog.initOwner(owner);
        dialog.setTitle("修改登录密码");
        dialog.setHeaderText("验证当前凭据，并设置新的 PIN 或本地密码");

        ChoiceBox<String> kind = new ChoiceBox<>();
        kind.getItems().setAll("数字 PIN", "本地密码");
        kind.setValue("数字 PIN");
        kind.setMaxWidth(Double.MAX_VALUE);
        PasswordField current = field("当前 PIN 或密码");
        PasswordField next = field("新的 4–12 位数字 PIN");
        PasswordField confirmation = field("再次输入新 PIN");
        Label error = new Label();
        error.getStyleClass().add("form-error");
        error.setWrapText(true);
        error.setVisible(false);
        error.setManaged(false);

        kind.valueProperty().addListener((observable, previous, selected) -> {
            boolean pin = "数字 PIN".equals(selected);
            next.setPromptText(pin ? "新的 4–12 位数字 PIN" : "至少 8 个字符的新密码");
            confirmation.setPromptText(pin ? "再次输入新 PIN" : "再次输入新密码");
        });

        GridPane fields = new GridPane();
        fields.setHgap(12);
        fields.setVgap(12);
        fields.addRow(0, label("凭据类型"), kind);
        fields.addRow(1, label("当前凭据"), current);
        fields.addRow(2, label("新凭据"), next);
        fields.addRow(3, label("确认新凭据"), confirmation);
        GridPane.setHgrow(kind, javafx.scene.layout.Priority.ALWAYS);
        GridPane.setHgrow(current, javafx.scene.layout.Priority.ALWAYS);
        GridPane.setHgrow(next, javafx.scene.layout.Priority.ALWAYS);
        GridPane.setHgrow(confirmation, javafx.scene.layout.Priority.ALWAYS);

        Label note = new Label("修改后，其他设备或窗口中的登录会话会立即失效。凭据只保存在本机。");
        note.setWrapText(true);
        note.getStyleClass().add("hint-label");
        VBox content = new VBox(12, fields, error, note);
        content.setPadding(new Insets(8, 0, 0, 0));
        content.setPrefWidth(480);
        dialog.getDialogPane().setContent(content);
        com.billing.ui.shell.ThemeManager.applyDialogSize(dialog.getDialogPane(), 640, 340);

        ButtonType save = new ButtonType("保存新凭据", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().setAll(save, ButtonType.CANCEL);
        dialog.getDialogPane().getStylesheets().addAll(
                CredentialChangeDialog.class.getResource("/css/theme-light.css").toExternalForm(),
                CredentialChangeDialog.class.getResource("/css/base.css").toExternalForm());
        dialog.getDialogPane().getStyleClass().add("credential-dialog");
        dialog.getDialogPane().lookupButton(save).addEventFilter(ActionEvent.ACTION, event -> {
            String message = validationMessage(kind.getValue(), current.getText(), next.getText(),
                    confirmation.getText());
            if (message != null) {
                error.setText(message);
                error.setVisible(true);
                error.setManaged(true);
                event.consume();
            }
        });
        dialog.setResultConverter(button -> button == save
                ? new Request("数字 PIN".equals(kind.getValue()) ? "PIN" : "PASSWORD",
                        current.getText().toCharArray(), next.getText().toCharArray())
                : null);
        javafx.application.Platform.runLater(current::requestFocus);
        return dialog.showAndWait();
    }

    private static PasswordField field(String prompt) {
        PasswordField field = new PasswordField();
        field.setPromptText(prompt);
        field.setPrefWidth(280);
        return field;
    }

    private static Label label(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("field-label");
        return label;
    }

    private static String validationMessage(String kind, String current, String next,
            String confirmation) {
        if (current == null || current.isBlank()) return "请输入当前 PIN 或密码。";
        if (!next.equals(confirmation)) return "两次输入的新凭据不一致。";
        if ("数字 PIN".equals(kind) && !next.matches("[0-9]{4,12}")) {
            return "PIN 必须为 4–12 位数字。";
        }
        if (!"数字 PIN".equals(kind) && next.length() < 8) {
            return "本地密码至少需要 8 个字符。";
        }
        return null;
    }

    public record Request(String kind, char[] currentSecret, char[] newSecret) implements AutoCloseable {
        @Override
        public void close() {
            Arrays.fill(currentSecret, '\0');
            Arrays.fill(newSecret, '\0');
        }
    }
}
