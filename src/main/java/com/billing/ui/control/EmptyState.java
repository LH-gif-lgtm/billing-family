package com.billing.ui.control;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

/**
 * 空状态：没有数据时给出"为什么空 + 可以做什么"，而不是一片空白。
 *
 * <p>家庭用户第一次打开软件时看到的大多是空列表，这是最容易被忽略、却最影响"能不能上手"的一屏。
 * 因此空状态必须有<b>三要素</b>：图标 + 一句人话 + 一个可执行的动作（动作可选，
 * 但"图标 + 标题 + 说明"必须有）。
 *
 * <h2>图标一律用矢量图标</h2>
 * {@link AppIcon} 的 24×24 线性图标：缩放不失真、颜色跟随主题、零外部文件。
 * V1 曾经支持传 emoji 文本当图标（分类与账户这类业务图标本就是 emoji），
 * V2 之后空状态一律使用矢量图标——界面图标不该跟着业务数据变，
 * 业务 emoji（分类的 🍚、账户的 💳）用在它们该出现的地方（表格单元格与卡片上）。
 */
public final class EmptyState extends VBox {

    private final Label titleLabel = new Label();
    private final Label hintLabel = new Label();
    private final Button actionButton = new Button();

    /** 构建空状态（图标名见 {@link AppIcon#names()}；名称写错会当场抛异常，而不是留一块空白）。 */
    public static EmptyState of(String iconName, String title, String hint) {
        EmptyState state = new EmptyState();
        state.getChildren().add(AppIcon.of(iconName, 40, 1.6));
        state.init(title, hint);
        return state;
    }

    /** 表格占位符专用：{@code TableView.setPlaceholder(EmptyState.of(...))} 一行搞定。 */
    public static EmptyState forTable(String iconName, String title, String hint) {
        return of(iconName, title, hint);
    }

    private EmptyState() {
        getStyleClass().add("empty-state");
        setAlignment(Pos.CENTER);
        setSpacing(12);

        titleLabel.getStyleClass().add("empty-state-title");
        hintLabel.getStyleClass().add("empty-state-hint");
        hintLabel.setWrapText(true);
        // 380 太窄：账户页那句「…显示它的余额构成（收入 / 支出 / 转账 / 调整）」会被截成省略号，
        // 而它右侧还有大片空余（实测截图确认）。放宽到 460 让说明能整句读完。
        hintLabel.setMaxWidth(460);
        hintLabel.setAlignment(Pos.CENTER);

        actionButton.getStyleClass().add("primary-button");
        actionButton.setVisible(false);
        actionButton.setManaged(false);
    }

    /** 把图标、标题、说明、动作按钮按固定顺序拼起来（顺序统一，各页面看起来才一致）。 */
    private void init(String title, String hint) {
        titleLabel.setText(title);
        hintLabel.setText(hint);
        getChildren().addAll(titleLabel, hintLabel, actionButton);
    }

    /** 设置可选的动作按钮（不设置则不显示）。 */
    public void setAction(String text, Runnable action) {
        actionButton.setText(text);
        actionButton.setOnAction(event -> action.run());
        actionButton.setVisible(true);
        actionButton.setManaged(true);
    }

    /**
     * 换一套说法（同一个空状态在不同条件下说不同的话）。
     *
     * <p>典型用法：账单页"空账本"与"筛没了"是同一个空状态，但两句话与两个动作完全不同。
     */
    public void setText(String title, String hint) {
        titleLabel.setText(title);
        hintLabel.setText(hint);
    }

    /**
     * 空状态是否具备三要素：图标 + 标题 + 说明。
     *
     * <p>由 {@code AccountsPageTest} 断言——这条规则（"空状态不许是一句光秃秃的提示"）
     * 如果只写在文档里，很快就会出现"这次赶时间，先放个 Label"。
     */
    public boolean hasThreeParts() {
        // 子节点顺序固定为：图标 → 标题 → 说明 → （可选）动作按钮
        boolean hasIcon = !getChildren().isEmpty()
                && getChildren().get(0) instanceof javafx.scene.layout.StackPane;
        return hasIcon && getChildren().size() >= 3
                && titleLabel.getText() != null && !titleLabel.getText().isBlank()
                && hintLabel.getText() != null && !hintLabel.getText().isBlank();
    }
}
