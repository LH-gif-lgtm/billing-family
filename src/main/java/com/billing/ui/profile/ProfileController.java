package com.billing.ui.profile;

import com.billing.app.AppContext;
import com.billing.domain.FamilyRole;
import com.billing.domain.IdentityStatus;
import com.billing.domain.UserIdentity;
import com.billing.ui.PageController;
import com.billing.ui.ToastCenter;
import com.billing.ui.UiErrors;
import com.billing.ui.confirm.ConfirmDialogs;
import com.billing.ui.control.AppIcon;
import com.billing.ui.security.CredentialChangeDialog;
import com.billing.ui.security.MemberLoginDialog;
import com.billing.ui.shell.NavItem;
import com.billing.ui.shell.PageNavigator;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import javafx.util.StringConverter;

/** 当前成员自己的入口。身份切换仍由 ShellController 统一清理页面与敏感缓存。 */
public final class ProfileController implements PageController {

    @FXML private StackPane profileAvatar;
    @FXML private Label profileName;
    @FXML private Label profileRole;
    @FXML private Label sessionStatus;
    @FXML private Button btnProfileSwitch;
    @FXML private Button btnProfileLogout;
    @FXML private Button btnFamilyPermissions;
    @FXML private Button btnChangeCredential;
    @FXML private VBox adminResetCard;
    @FXML private ComboBox<UserIdentity> resetMemberBox;
    @FXML private Button btnResetCredential;

    @FXML
    private void initialize() {
        profileAvatar.getChildren().setAll(AppIcon.of("member", 30, 2.0));
        btnProfileSwitch.setGraphic(AppIcon.of("member", 18));
        btnProfileLogout.setGraphic(AppIcon.of("close", 18));
        btnFamilyPermissions.setGraphic(AppIcon.of("security", 18));
        btnChangeCredential.setGraphic(AppIcon.of("security", 18));
        btnResetCredential.setGraphic(AppIcon.of("warning", 18));
        resetMemberBox.setConverter(new StringConverter<>() {
            @Override public String toString(UserIdentity identity) {
                return identity == null ? "" : memberLabel(identity);
            }
            @Override public UserIdentity fromString(String value) { return null; }
        });
    }

    @Override
    public void onShow() {
        refresh();
    }

    private void refresh() {
        var services = AppContext.current().services();
        var current = services.securitySession().requireCurrent();
        String name = services.members().findById(current.memberId())
                .map(com.billing.domain.Member::name)
                .orElse("成员 " + current.memberId());
        profileName.setText(name);
        profileRole.setText(roleLabel(current.role()));
        sessionStatus.setText("当前身份已在本机验证 · 数据仅保存在这台电脑");
        boolean admin = current.role() == FamilyRole.ADMIN;
        adminResetCard.setVisible(admin);
        adminResetCard.setManaged(admin);
        resetMemberBox.getItems().setAll(admin
                ? services.familyCollaborationService().identities(current).stream()
                        .filter(identity -> identity.id() != current.identityId())
                        .filter(identity -> identity.status() != IdentityStatus.INACTIVE)
                        .toList()
                : java.util.List.of());
        if (!resetMemberBox.getItems().isEmpty()) resetMemberBox.getSelectionModel().selectFirst();
        btnResetCredential.setDisable(resetMemberBox.getItems().isEmpty());
    }

    @FXML
    private void onSwitchMember() {
        PageNavigator.switchMember();
    }

    @FXML
    private void onLogout() {
        PageNavigator.logout();
    }

    @FXML
    private void onFamilyPermissions() {
        PageNavigator.open(NavItem.FAMILY);
    }

    @FXML
    private void onChangeCredential() {
        CredentialChangeDialog.show(window()).ifPresent(request -> {
            try (request) {
                var services = AppContext.current().services();
                var replacement = services.familyCollaborationService().changeOwnCredential(
                        services.securitySession().requireCurrent(), request.currentSecret(),
                        request.kind(), request.newSecret());
                services.securitySession().adoptReverified(replacement);
                ToastCenter.show("登录凭据已更新，其他登录会话已退出");
                refresh();
            } catch (RuntimeException e) {
                UiErrors.show(window(), e);
            }
        });
    }

    @FXML
    private void onResetCredential() {
        UserIdentity target = resetMemberBox.getValue();
        if (target == null) return;
        String name = memberName(target);
        if (!ConfirmDialogs.confirmDangerous(window(), "重置成员登录凭据",
                "将「" + name + "」恢复为首次登录状态？",
                "旧 PIN 或密码会立即失效，该成员在其他窗口中的会话将退出；下次登录时需要自行设置新 PIN。",
                "重置凭据")) return;
        var services = AppContext.current().services();
        var current = services.securitySession().requireCurrent();
        MemberLoginDialog.reverify(window(), current).ifPresent(verified -> {
            try {
                services.securitySession().adoptReverified(verified);
                services.familyCollaborationService().resetCredential(verified, target.id());
                ToastCenter.show("已重置「" + name + "」的登录凭据");
                refresh();
            } catch (RuntimeException e) {
                UiErrors.show(window(), e);
            }
        });
    }

    private String memberLabel(UserIdentity identity) {
        return memberName(identity) + " · " + roleLabel(identity.role())
                + (identity.requiresSetup() ? " · 待设置" : "");
    }

    private String memberName(UserIdentity identity) {
        return AppContext.current().services().members().findById(identity.memberId())
                .map(com.billing.domain.Member::name).orElse("成员 " + identity.memberId());
    }

    private Window window() {
        return profileName.getScene() == null ? null : profileName.getScene().getWindow();
    }

    private static String roleLabel(FamilyRole role) {
        return switch (role) {
            case ADMIN -> "家庭管理员";
            case MEMBER -> "普通成员";
            case GUEST -> "访客 · 只读";
        };
    }
}
