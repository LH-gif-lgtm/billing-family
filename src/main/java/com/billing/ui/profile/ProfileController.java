package com.billing.ui.profile;

import com.billing.app.AppContext;
import com.billing.domain.FamilyRole;
import com.billing.ui.PageController;
import com.billing.ui.control.AppIcon;
import com.billing.ui.shell.NavItem;
import com.billing.ui.shell.PageNavigator;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;

/** 当前成员自己的入口。身份切换仍由 ShellController 统一清理页面与敏感缓存。 */
public final class ProfileController implements PageController {

    @FXML private StackPane profileAvatar;
    @FXML private Label profileName;
    @FXML private Label profileRole;
    @FXML private Label sessionStatus;
    @FXML private Button btnProfileSwitch;
    @FXML private Button btnProfileLogout;
    @FXML private Button btnFamilyPermissions;

    @FXML
    private void initialize() {
        profileAvatar.getChildren().setAll(AppIcon.of("member", 30, 2.0));
        btnProfileSwitch.setGraphic(AppIcon.of("member", 18));
        btnProfileLogout.setGraphic(AppIcon.of("close", 18));
        btnFamilyPermissions.setGraphic(AppIcon.of("security", 18));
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

    private static String roleLabel(FamilyRole role) {
        return switch (role) {
            case ADMIN -> "家庭管理员";
            case MEMBER -> "普通成员";
            case GUEST -> "访客 · 只读";
        };
    }
}
