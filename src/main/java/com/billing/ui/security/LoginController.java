package com.billing.ui.security;

import com.billing.app.AppContext;
import com.billing.domain.FamilyRole;
import com.billing.domain.IdentityStatus;
import com.billing.domain.UserIdentity;
import com.billing.infra.AppException;
import com.billing.security.AccessContext;
import com.billing.ui.control.AppIcon;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

/** 独立登录窗口控制器。只编排交互，认证和锁定规则仍由 AuthenticationService 执行。 */
public final class LoginController {

    @FXML private VBox memberStep;
    @FXML private VBox secretStep;
    @FXML private VBox memberList;
    @FXML private Label selectedName;
    @FXML private Label selectedRole;
    @FXML private Label secretTitle;
    @FXML private Label secretHint;
    @FXML private Label errorLabel;
    @FXML private PasswordField secretField;
    @FXML private PasswordField confirmField;
    @FXML private Button btnContinue;
    @FXML private Button btnLogin;
    @FXML private StackPane securityMark;

    private final ToggleGroup members = new ToggleGroup();
    private Stage stage;
    private UserIdentity selected;
    private AccessContext result;
    private boolean setupMode;

    @FXML
    private void initialize() {
        securityMark.getChildren().setAll(AppIcon.of("security", 22, 2.0));
        btnContinue.setGraphic(AppIcon.of("arrow-right", 16));
        btnLogin.setGraphic(AppIcon.of("check", 16));
        showMemberStep();
        hideError();
    }

    void configure(Stage stage) {
        this.stage = stage;
        List<UserIdentity> active = AppContext.current().services().authenticationService().identities()
                .stream().filter(identity -> identity.status() != IdentityStatus.INACTIVE).toList();
        for (UserIdentity identity : active) {
            String name = memberName(identity);
            ToggleButton choice = new ToggleButton(name + "\n" + roleLabel(identity.role()));
            choice.setMaxWidth(Double.MAX_VALUE);
            choice.setToggleGroup(members);
            choice.setGraphic(AppIcon.of("member", 22, 1.8));
            choice.getStyleClass().add("login-member-card");
            choice.setUserData(identity);
            memberList.getChildren().add(choice);
        }
        members.selectedToggleProperty().addListener((observable, previous, current) -> {
            selected = current == null ? null : (UserIdentity) current.getUserData();
            btnContinue.setDisable(selected == null);
        });
        if (!members.getToggles().isEmpty()) {
            members.selectToggle(members.getToggles().get(0));
        }
    }

    Optional<AccessContext> result() {
        return Optional.ofNullable(result);
    }

    @FXML
    private void onContinue() {
        if (selected == null) return;
        setupMode = selected.requiresSetup();
        selectedName.setText(memberName(selected));
        selectedRole.setText(roleLabel(selected.role()));
        secretTitle.setText(setupMode ? "首次使用，设置本地 PIN" : "欢迎回来");
        secretHint.setText(setupMode
                ? "请设置 4–12 位数字 PIN。凭据只保存在这台电脑。"
                : "输入本地 PIN 或密码，继续进入家庭账本。");
        secretField.setPromptText(setupMode ? "输入新 PIN" : "PIN 或密码");
        confirmField.setVisible(setupMode);
        confirmField.setManaged(setupMode);
        btnLogin.setText(setupMode ? "保存并登录" : "安全登录");
        memberStep.setVisible(false);
        memberStep.setManaged(false);
        secretStep.setVisible(true);
        secretStep.setManaged(true);
        stage.setTitle("家庭成员登录");
        hideError();
        // 新步骤刚切换为可见时，默认按钮会先取得焦点。等布局完成后再把焦点
        // 交给凭据输入框，键盘用户可以直接输入，也让自动化截图稳定复现真实流程。
        Platform.runLater(() -> {
            secretStep.applyCss();
            secretStep.layout();
            Platform.runLater(secretField::requestFocus);
        });
    }

    @FXML
    private void onBack() {
        clearSecrets();
        showMemberStep();
        stage.setTitle("家庭成员登录");
    }

    @FXML
    private void onLogin() {
        char[] secret = secretField.getText().toCharArray();
        char[] confirmation = confirmField.getText().toCharArray();
        try {
            if (secret.length == 0) {
                showError("请输入 PIN 或本地密码。");
                return;
            }
            if (setupMode && !Arrays.equals(secret, confirmation)) {
                showError("两次输入的 PIN 不一致，请重新输入。");
                return;
            }
            var authentication = AppContext.current().services().authenticationService();
            if (setupMode) {
                authentication.initializeCredential(selected.id(), "PIN", secret);
                setupMode = false;
            }
            result = authentication.authenticate(selected.id(), secret);
            stage.close();
        } catch (RuntimeException failure) {
            showError(failure instanceof AppException appFailure
                    ? appFailure.userMessage()
                    : "暂时无法登录，请稍后重试。");
            secretField.clear();
            confirmField.clear();
            Platform.runLater(secretField::requestFocus);
        } finally {
            Arrays.fill(secret, '\0');
            Arrays.fill(confirmation, '\0');
        }
    }

    @FXML
    private void onCancel() {
        clearSecrets();
        stage.close();
    }

    private void showMemberStep() {
        memberStep.setVisible(true);
        memberStep.setManaged(true);
        secretStep.setVisible(false);
        secretStep.setManaged(false);
    }

    private void showError(String message) {
        errorLabel.setText(message);
        errorLabel.setVisible(true);
        errorLabel.setManaged(true);
    }

    private void hideError() {
        errorLabel.setText("");
        errorLabel.setVisible(false);
        errorLabel.setManaged(false);
    }

    private void clearSecrets() {
        secretField.clear();
        confirmField.clear();
        hideError();
    }

    private static String memberName(UserIdentity identity) {
        return AppContext.current().services().members().findById(identity.memberId())
                .map(com.billing.domain.Member::name).orElse("成员 " + identity.memberId());
    }

    private static String roleLabel(FamilyRole role) {
        return switch (role) {
            case ADMIN -> "家庭管理员";
            case MEMBER -> "普通成员";
            case GUEST -> "访客 · 只读";
        };
    }
}
