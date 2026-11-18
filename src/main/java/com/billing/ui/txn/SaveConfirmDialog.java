package com.billing.ui.txn;

import com.billing.service.SaveOutcome;
import java.util.List;
import javafx.geometry.Insets;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/**
 * "疑似重复 / 金额异常 / 日期异常 / 余额将转负"的确认对话框（G-09/G-11/G-12/G-17）。
 *
 * <p>两条设计原则：
 * <ol>
 *   <li><b>提示而不阻断</b>：按钮是「返回检查」与「仍然添加」，没有"禁止保存"这一项——
 *       用户的真实业务可能就是这样（例如真的买了两份同样的东西）；界面的责任是让他确认，不是替他决定；</li>
 *   <li><b>说清依据</b>：疑似重复时必须显示那一笔的原文（时间、金额、分类、备注），
 *       否则用户只能凭记忆判断"是不是重复"。</li>
 * </ol>
 *
 * <p>默认焦点在「返回检查」上：误按回车不会导致误记账。
 */
public final class SaveConfirmDialog extends Dialog<Boolean> {

    public SaveConfirmDialog(Window owner, List<SaveOutcome.Warning> warnings) {
        if (owner != null) {
            initOwner(owner);
        }
        setTitle("请确认这笔账单");
        setHeaderText("发现 " + warnings.size() + " 处需要确认的地方");

        VBox content = new VBox(10);
        content.setPadding(new Insets(10));
        for (SaveOutcome.Warning warning : warnings) {
            Label title = new Label("· " + warning.kind().label());
            title.getStyleClass().add("warning-title");
            Label message = new Label(warning.message());
            message.setWrapText(true);
            message.setMaxWidth(460);
            content.getChildren().addAll(title, message);
            if (warning.related() != null) {
                Label related = new Label(String.format("最相似的既有记录：%s %s %s%s",
                        com.billing.infra.Formatters.toDisplay(warning.related().txn().txnTime()),
                        warning.related().txn().amountMinor().format(),
                        warning.related().categoryPath().isEmpty()
                                ? warning.related().accountPath() : warning.related().categoryPath(),
                        warning.related().txn().remark() == null
                                ? "" : "「" + warning.related().txn().remark() + "」"));
                related.setWrapText(true);
                related.setMaxWidth(460);
                related.getStyleClass().add("hint-label");
                content.getChildren().add(related);
            }
        }
        getDialogPane().setContent(content);
        com.billing.ui.shell.ThemeManager.applyDialogSize(getDialogPane(), 640, 280);

        ButtonType addAnyway = new ButtonType("仍然添加", ButtonBar.ButtonData.OK_DONE);
        ButtonType back = new ButtonType("返回检查", ButtonBar.ButtonData.CANCEL_CLOSE);
        getDialogPane().getButtonTypes().setAll(back, addAnyway);

        var backButton = getDialogPane().lookupButton(back);
        if (backButton != null) {
            backButton.requestFocus();
        }
        setResultConverter(button -> button == addAnyway);
    }

    /** 供测试与调用方使用：确认结果的语义化入口。 */
    public boolean isConfirmed() {
        return getResult() != null && getResult();
    }
}
