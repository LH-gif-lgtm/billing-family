package com.billing.ui.control;

import com.billing.domain.DomainException;
import com.billing.domain.Money;
import java.util.Optional;

/**
 * 金额输入框的解析与校验逻辑（纯逻辑，便于测试）。
 *
 * <p>刻意与 JavaFX 控件分离：控件的输入体验（清洗、即时提示、失焦补齐两位小数）依赖界面事件，
 * 难以在无界面环境测试；而"这段话能不能解析成金额、为什么不行"是最该被测试的部分。
 * 因此 {@code MoneyField} 只负责把文本交给本类，并展示本类给出的结论。
 *
 * <p>解析规则本身复用 {@link Money#parse(String)}（允许 ¥、千分位、全角数字、会计负数），
 * 本类额外负责"空输入"与"错误文案"的呈现：
 * <ul>
 *   <li>空输入返回 {@code empty} 值且<b>不报错</b>（字段还没填完，不该立刻红字）；</li>
 *   <li>有内容但解析失败时给出具体原因（带原文），而不是笼统的"输入有误"（G-45）。</li>
 * </ul>
 */
public final class MoneyInput {

    private MoneyInput() {
    }

    /** 解析结果：要么得到金额，要么得到一条可展示的原因；两者都可能为空（表示"尚未填写"）。 */
    public record Result(Optional<Money> value, Optional<String> error) {

        public boolean hasValue() {
            return value.isPresent();
        }

        public boolean hasError() {
            return error.isPresent();
        }

        /** 空白输入。 */
        static Result blank() {
            return new Result(Optional.empty(), Optional.empty());
        }

        static Result ok(Money money) {
            return new Result(Optional.of(money), Optional.empty());
        }

        static Result failed(String message) {
            return new Result(Optional.empty(), Optional.of(message));
        }
    }

    /**
     * 解析金额输入。
     *
     * <p>空输入不算错误（用户还在输入）；非空但无法解析、或超上限时给出原因。
     */
    public static Result parse(String raw) {
        if (raw == null || raw.strip().isEmpty()) {
            return Result.blank();
        }
        try {
            Money money = Money.parse(raw);
            if (Math.abs(money.toMinor()) > Money.MAX_TXN_MINOR) {
                return Result.failed(String.format("单笔金额不能超过 %s",
                        Money.ofMinor(Money.MAX_TXN_MINOR).format()));
            }
            return Result.ok(money);
        } catch (DomainException e) {
            return Result.failed(e.userMessage());
        }
    }

    /** 记账用金额：必须存在且为正；否则抛出领域异常（错误文案已是人话）。 */
    public static Money requirePositiveAmount(String raw) {
        return parse(raw).value()
                .orElseThrow(() -> new DomainException(raw == null || raw.strip().isEmpty()
                        ? "请填写金额" : "无法识别金额「" + raw.strip() + "」"))
                .requirePositive()
                .requireWithinTxnLimit();
    }

    /**
     * 把已解析的金额回填成输入框文本（失焦时用），例如 {@code 68} → {@code 68.00}。
     *
     * <p>只在"当前文本不是金额"或"小数位不足"时套用，避免用户正在输入 {@code 68.} 时被打断。
     */
    public static String formatForInput(Money money) {
        return money == null ? "" : money.toPlainString();
    }

    /** 判断当前文本是否已经是规范写法（用于决定要不要在失焦时改写）。 */
    public static boolean isNormalized(String raw, Money money) {
        if (money == null || raw == null) {
            return false;
        }
        return raw.strip().equals(money.toPlainString());
    }
}
