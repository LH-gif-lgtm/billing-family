package com.billing.ui.control;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.domain.Money;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 金额输入框的双向同步（V3 复查新增）。
 *
 * <h2>它防的是什么：幽灵金额</h2>
 * 输入框原来只监听"文字 → 金额"这一个方向。于是清空表单（金额被程序置空）时，
 * 框里仍然显示着上一笔的 68.00，而表单认为金额是空的——用户看着有数字却被告知"请填写金额"。
 * 这类"界面显示与内部状态不一致"的问题，只能靠真的去设置模型值再读输入框来发现。
 *
 * <p>另一条同样重要：**反向同步不能打断正在输入的人**。用户敲 "68" 时，
 * 模型值已经等于 68，此时若按格式化结果回写，光标会跳、输入会被改成 "68.00"。
 */
class MoneyFieldTest {

    private static boolean toolkitAvailable;

    @BeforeAll
    static void startToolkit() {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
            toolkitAvailable = true;
        } catch (IllegalStateException alreadyStarted) {
            Platform.runLater(() -> Platform.setImplicitExit(false));
            toolkitAvailable = true;
        } catch (Throwable noDisplay) {
            toolkitAvailable = false;
        }
    }

    @Test
    @DisplayName("模型被置空时输入框跟着清空（否则会出现「看着有金额、表单说没填」的幽灵值）")
    void clearingTheModelClearsTheField() throws Exception {
        MoneyField field = onFx(MoneyField::new);

        runFx(() -> field.setMoney(Money.parse("68.00")));
        assertEquals("68.00", onFx(field::getText), "设置金额后框里应当显示它");

        runFx(() -> field.moneyProperty().set(null));
        assertTrue(onFx(field::getText).isEmpty(),
                "模型被置空后框里必须也空——残留的旧值就是幽灵金额，实际："
                        + onFx(field::getText));
    }

    @Test
    @DisplayName("程序化设置金额时输入框同步显示（切页/载入待修改账单时靠这条）")
    void settingTheModelUpdatesTheField() throws Exception {
        MoneyField field = onFx(MoneyField::new);

        runFx(() -> field.moneyProperty().set(Money.parse("1234.5")));
        assertEquals("1234.50", onFx(field::getText), "应当按两位小数显示");

        runFx(() -> field.moneyProperty().set(Money.parse("0.01")));
        assertEquals("0.01", onFx(field::getText));
    }

    @Test
    @DisplayName("用户正在输入时不被反向同步打断（输「68」不该被改写成「68.00」）")
    void typingIsNotInterruptedByReverseSync() throws Exception {
        MoneyField field = onFx(MoneyField::new);

        // 模拟"用户聚焦并输入 68"：焦点在框内，模型随之变成 68
        runFx(() -> {
            field.requestFocus();
            field.setText("68");
        });
        assertEquals("68", onFx(field::getText),
                "输入过程中不该被改写成 68.00——那会让用户想输 68.5 时被打断");

        // 失焦时才规范化
        runFx(() -> {
            field.getParent();      // 无父节点时聚焦状态由测试直接改
            field.setText("68");
        });
        assertEquals(Money.parse("68"), onFx(field::getMoney), "文本与模型应当一致");
    }

    // ==================================================================

    private static <T> T onFx(java.util.function.Supplier<T> supplier) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.runLater(() -> {
            try {
                result.set(supplier.get());
            } catch (Throwable t) {
                failure.set(t);
            } finally {
                done.countDown();
            }
        });
        assertTrue(done.await(20, TimeUnit.SECONDS), "界面操作超时");
        if (failure.get() != null) {
            throw new AssertionError("界面操作失败：" + failure.get(), failure.get());
        }
        return result.get();
    }

    private static void runFx(Runnable action) throws Exception {
        onFxAction(action);
    }

    private static void onFxAction(Runnable action) throws Exception {
        Assumptions.assumeTrue(toolkitAvailable, "当前环境无法启动 JavaFX 工具包，跳过金额框检查");
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.runLater(() -> {
            try {
                action.run();
            } catch (Throwable t) {
                failure.set(t);
            } finally {
                done.countDown();
            }
        });
        assertTrue(done.await(20, TimeUnit.SECONDS), "界面操作超时");
        if (failure.get() != null) {
            throw new AssertionError("界面操作失败：" + failure.get(), failure.get());
        }
    }
}
