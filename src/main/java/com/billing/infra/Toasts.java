package com.billing.infra;

import javafx.animation.FadeTransition;
import javafx.animation.PauseTransition;
import javafx.animation.SequentialTransition;
import javafx.scene.control.Label;
import javafx.scene.layout.Pane;
import javafx.util.Duration;

/**
 * 轻量提示（Toast）——普通操作的结果反馈方式（G-44：禁止成功弹窗轰炸）。
 *
 * <p>只有危险操作与失败才使用模态对话框；保存成功、已作废这类日常反馈一律用本类：
 * 右下角浮层、自动消失、不打断用户操作。
 *
 * <p>多条提示会依次堆叠，不会互相覆盖。
 */
public final class Toasts {

    private static final Duration FADE_IN = Duration.millis(150);
    private static final Duration VISIBLE = Duration.millis(2200);
    private static final Duration FADE_OUT = Duration.millis(250);

    private final Pane host;

    /**
     * @param host 承载提示的容器（通常是窗口右下角的 VBox 浮层）
     */
    public Toasts(Pane host) {
        this.host = host;
    }

    /** 普通成功/信息提示。 */
    public void info(String message) {
        show(message, "toast-info");
    }

    /** 需要用户知晓但不阻断的提示（如"余额将为负"的提醒已经处理完的结果）。 */
    public void warn(String message) {
        show(message, "toast-warn");
    }

    /** 操作失败提示。失败若要用户做决定，应改用对话框而非 Toast。 */
    public void error(String message) {
        show(message, "toast-error");
    }

    private void show(String message, String styleClass) {
        Label label = new Label(message);
        label.getStyleClass().addAll("toast", styleClass);
        label.setWrapText(true);
        label.setMaxWidth(360);
        label.setOpacity(0);
        host.getChildren().add(label);

        FadeTransition fadeIn = new FadeTransition(FADE_IN, label);
        fadeIn.setToValue(1);
        PauseTransition stay = new PauseTransition(VISIBLE);
        FadeTransition fadeOut = new FadeTransition(FADE_OUT, label);
        fadeOut.setToValue(0);

        SequentialTransition sequence = new SequentialTransition(fadeIn, stay, fadeOut);
        sequence.setOnFinished(e -> host.getChildren().remove(label));
        sequence.play();
    }
}
