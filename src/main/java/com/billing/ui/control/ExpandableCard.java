package com.billing.ui.control;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * 可展开/收起的卡片（第四阶段 E 视觉精修）。
 *
 * <p>用途：把"计算依据 / 公式 / 统计口径"这类长说明收进第二层，默认界面只保留
 * 结论与一句话解释——展开与收起是真实的按钮交互，不是静态排版。
 *
 * <p>标题行 = 标题 + 状态徽标（可选）+ 右对齐的「展开 / 收起」切换按钮；
 * 内容区 {@code visible/managed} 随按钮切换。样式复用封存设计系统：
 * 卡片底（.card）由调用方或本类的 card 样式提供，按钮用 ghost 形态的小号样式。
 */
public final class ExpandableCard extends VBox {

    private final VBox detailBox = new VBox(8);
    private final Button toggle = new Button("展开依据");
    private boolean expanded;

    public ExpandableCard(String title, Node... titleBadges) {
        getStyleClass().add("card");
        setSpacing(8);

        HBox header = new HBox(8);
        header.setAlignment(Pos.CENTER_LEFT);
        javafx.scene.control.Label titleLabel = new javafx.scene.control.Label(title);
        titleLabel.getStyleClass().add("card-title");
        titleLabel.setWrapText(true);
        header.getChildren().add(titleLabel);
        header.getChildren().addAll(titleBadges);
        Region spacer = new Region();
        HBox.setHgrow(spacer, javafx.scene.layout.Priority.ALWAYS);
        toggle.getStyleClass().addAll("ghost-button", "expand-toggle");
        toggle.setOnAction(event -> setExpanded(!expanded));
        header.getChildren().addAll(spacer, toggle);

        detailBox.setVisible(false);
        detailBox.setManaged(false);
        detailBox.getStyleClass().add("expandable-detail");

        getChildren().addAll(header, detailBox);
    }

    /** 摘要行（默认始终可见，位于标题与展开区之间）。 */
    public void addSummary(Node node) {
        // 摘要插在 header 之后、detailBox 之前
        getChildren().add(getChildren().size() - 1, node);
    }

    /** 展开区内容（只在展开后可见）。 */
    public void addDetail(Node node) {
        detailBox.getChildren().add(node);
    }

    public void setExpanded(boolean value) {
        expanded = value;
        detailBox.setVisible(expanded);
        detailBox.setManaged(expanded);
        toggle.setText(expanded ? "收起依据" : "展开依据");
    }

    public boolean isExpanded() {
        return expanded;
    }

    /** 切换按钮（测试与自动化截图用真实 fire() 驱动）。 */
    public Button toggleButton() {
        return toggle;
    }
}
