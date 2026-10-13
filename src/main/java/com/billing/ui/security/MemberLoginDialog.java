package com.billing.ui.security;

import com.billing.app.AppContext;
import com.billing.domain.UserIdentity;
import com.billing.security.AccessContext;
import com.billing.ui.UiErrors;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javafx.geometry.Insets;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/** Blocking local login used before any financial page is materialized. */
public final class MemberLoginDialog {
    private MemberLoginDialog() { }

    public static Optional<AccessContext> show(Window owner) {
        var services = AppContext.current().services();
        List<Option> options = new ArrayList<>();
        for (UserIdentity identity : services.authenticationService().identities()) {
            if (identity.status() == com.billing.domain.IdentityStatus.INACTIVE) continue;
            String name = services.members().findById(identity.memberId())
                    .map(com.billing.domain.Member::name).orElse("成员 " + identity.memberId());
            options.add(new Option(identity, name));
        }
        if (options.isEmpty()) return Optional.empty();

        ChoiceDialog<Option> chooser = new ChoiceDialog<>(options.get(0), options);
        initOwnerWhenReady(chooser, owner);
        chooser.setTitle("家庭成员登录");
        chooser.setHeaderText("选择正在使用 Billing 的家庭成员");
        chooser.setContentText("成员");
        Optional<Option> selected = chooser.showAndWait();
        if (selected.isEmpty()) return Optional.empty();
        Option option = selected.get();

        while (true) {
            Dialog<char[]> secretDialog = secretDialog(owner, option.identity().requiresSetup());
            Optional<char[]> secret = secretDialog.showAndWait();
            if (secret.isEmpty()) return Optional.empty();
            try {
                if (option.identity().requiresSetup()) {
                    services.authenticationService().initializeCredential(option.identity().id(), "PIN",
                            secret.get());
                }
                return Optional.of(services.authenticationService().authenticate(option.identity().id(),
                        secret.get()));
            } catch (RuntimeException failure) {
                UiErrors.show(owner, failure);
            } finally {
                java.util.Arrays.fill(secret.get(), '\0');
            }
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
        VBox content = new VBox(8, new Label(setup ? "凭据只保存在这台电脑。" : "财务数据不会离开本机。"), first);
        PasswordField second = new PasswordField();
        if (setup) {
            second.setPromptText("再次输入 PIN");
            content.getChildren().add(second);
        }
        content.setPadding(new Insets(8, 0, 0, 0));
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

    private record Option(UserIdentity identity, String name) {
        @Override public String toString() { return name + " · " + identity.role().name(); }
    }
}
