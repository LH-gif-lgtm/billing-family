package com.billing.ui.security;

import com.billing.app.AppContext;
import com.billing.security.AccessContext;
import com.billing.ui.UiErrors;
import java.io.IOException;
import java.util.Optional;
import javafx.geometry.Insets;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

/** Blocking local login used before any financial page is materialized. */
public final class MemberLoginDialog {
    private MemberLoginDialog() { }

    public static Optional<AccessContext> show(Window owner) {
        boolean hasActiveIdentity = AppContext.current().services().authenticationService().identities()
                .stream().anyMatch(identity -> identity.status()
                        != com.billing.domain.IdentityStatus.INACTIVE);
        if (!hasActiveIdentity) {
            return Optional.empty();
        }
        try {
            FXMLLoader loader = new FXMLLoader(MemberLoginDialog.class.getResource("/fxml/login.fxml"));
            Parent root = loader.load();
            LoginController controller = loader.getController();
            Stage login = new Stage();
            login.setTitle("家庭成员登录");
            login.initModality(Modality.APPLICATION_MODAL);
            if (owner != null && owner.getScene() != null) {
                login.initOwner(owner);
            }
            // 登录是用户看到的第一屏：字号跟随设置，窗口比内容再留一圈，避免 150% 以上时
            // 成员卡片和 PIN 输入框挤在一起。小屏/高 DPI 下不能死守 960×660，否则窗口会比
            // 可用桌面还高；这里取桌面可用区域与目标尺寸的较小值，并在矮屏上收敛字号。
            var bounds = javafx.stage.Screen.getPrimary().getVisualBounds();
            double sceneWidth = Math.max(760, Math.min(960, bounds.getWidth() - 48));
            double sceneHeight = Math.max(520, Math.min(660, bounds.getHeight() - 48));
            double fontScale = Math.min(com.billing.ui.shell.ThemeManager.currentScale(),
                    sceneHeight < 620 ? 1.3 : 2.0);
            root.setStyle("-fx-font-size: "
                    + Math.round(com.billing.ui.shell.ThemeManager.BASE_FONT_SIZE * fontScale) + "px;");
            Scene scene = new Scene(root, sceneWidth, sceneHeight);
            scene.getStylesheets().addAll(
                    MemberLoginDialog.class.getResource("/css/theme-light.css").toExternalForm(),
                    MemberLoginDialog.class.getResource("/css/base.css").toExternalForm());
            login.setScene(scene);
            login.setMinWidth(Math.min(900, sceneWidth));
            login.setMinHeight(Math.min(620, sceneHeight));
            login.setResizable(false);
            controller.configure(login);
            login.setOnShown(event -> login.centerOnScreen());
            login.showAndWait();
            return controller.result();
        } catch (IOException failure) {
            throw new IllegalStateException("无法加载成员登录界面。", failure);
        }
    }

    public static Optional<AccessContext> reverify(Window owner, AccessContext current) {
        Dialog<char[]> dialog = secretDialog(owner, false);
        dialog.setTitle("再次验证身份");
        dialog.setHeaderText("这项重要操作需要再次确认当前成员身份");
        Optional<char[]> secret = dialog.showAndWait();
        if (secret.isEmpty()) return Optional.empty();
        try {
            return Optional.of(AppContext.current().services().authenticationService()
                    .reverify(current, secret.get()));
        } catch (RuntimeException failure) {
            UiErrors.show(owner, failure);
            return Optional.empty();
        } finally {
            java.util.Arrays.fill(secret.get(), '\0');
        }
    }

    private static Dialog<char[]> secretDialog(Window owner, boolean setup) {
        Dialog<char[]> dialog = new Dialog<>();
        initOwnerWhenReady(dialog, owner);
        dialog.setTitle(setup ? "设置本地 PIN" : "成员登录");
        dialog.setHeaderText(setup ? "首次使用：设置 4–12 位数字 PIN" : "输入本地 PIN 或密码");
        PasswordField first = new PasswordField();
        first.setPromptText(setup ? "新 PIN" : "PIN 或密码");
        first.setPrefWidth(460);
        first.setPrefHeight(42);
        VBox content = new VBox(10, new Label(setup ? "凭据只保存在这台电脑。" : "财务数据不会离开本机。"), first);
        PasswordField second = new PasswordField();
        if (setup) {
            second.setPromptText("再次输入 PIN");
            second.setPrefWidth(460);
            second.setPrefHeight(42);
            content.getChildren().add(second);
        }
        content.setPadding(new Insets(12, 0, 0, 0));
        // 旧的二次验证弹窗只有几行控件，Windows 上默认宽度约 300px，中文字号一放大就挤成两行。
        com.billing.ui.shell.ThemeManager.applyDialogSize(dialog.getDialogPane(), 640, 300);
        dialog.getDialogPane().setContent(content);
        ButtonType confirm = new ButtonType(setup ? "保存并登录" : "登录", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(confirm, ButtonType.CANCEL);
        dialog.setResultConverter(button -> {
            if (button != confirm) return null;
            if (setup && !first.getText().equals(second.getText())) {
                throw new com.billing.infra.BusinessException("两次输入的 PIN 不一致。");
            }
            return first.getText().toCharArray();
        });
        return dialog;
    }

    /**
     * 应用首次登录发生在主 Scene 装配之前。部分 JavaFX 版本对“没有 Scene 的 Stage”调用
     * {@code Dialog.initOwner} 会在内部直接空指针；此时让登录框作为独立模态窗口显示即可。
     * 主窗口已经显示后的成员切换和二次验证仍会正常绑定 owner。
     */
    private static void initOwnerWhenReady(Dialog<?> dialog, Window owner) {
        if (owner != null && owner.getScene() != null) {
            dialog.initOwner(owner);
        }
    }
}
