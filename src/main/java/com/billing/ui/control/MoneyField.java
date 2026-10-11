package com.billing.ui.control;

import com.billing.domain.Money;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.SimpleObjectProperty;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;

/**
 * 金额输入框：清洗输入、即时校验、失焦补齐两位小数（G-01~G-05）。
 *
 * <p>只做"输入体验"，解析逻辑在 {@link MoneyInput} 里（那样才可以测试）。
 *
 * <p>交互约定：
 * <ul>
 *   <li>输入过程中<b>不</b>把 68 改写成 68.00，否则用户想输 68.5 时会被打断；</li>
 *   <li>失焦时才补齐两位小数，并给出解析结论；</li>
 *   <li>解析失败时加红色边框与提示气泡，但<b>不清空用户输入</b>——清空等于替用户做决定。</li>
 * </ul>
 */
public final class MoneyField extends TextField {

    /** 解析出的金额；输入为空或非法时为空。 */
    private final ObjectProperty<Money> money = new SimpleObjectProperty<>(null);

    /** 是否存在输入错误（界面据此加样式）。 */
    private final ReadOnlyBooleanWrapper invalid = new ReadOnlyBooleanWrapper(false);

    private final Tooltip errorTip = new Tooltip();

    public MoneyField() {
        getStyleClass().add("money-field");
        setPromptText("0.00");
        setTooltip(errorTip);

        textProperty().addListener((observable, old, now) -> updateState(now));
        // money → text 的反向同步。
        //
        // 少了它会出现"幽灵金额"：清空表单（金额被置空）或程序化设置金额时输入框仍显示旧值，
        // 用户看着框里有 68.00、表单却认为金额为空，保存被拒还找不到原因。
        //
        // 两条纪律：① 用户正在输入且输入值已经等于模型值时不打断他（否则"68"会被改写成"68.00"）；
        // ② 失焦时才做规范化，输入过程中不擅自改写。
        money.addListener((observable, old, now) -> {
            if (now == null) {
                if (!getText().isBlank() && !isFocused()) {
                    setText("");
                }
                return;
            }
            // 判据只看"框里的文字是不是已经表示同一个金额"，**不看焦点**：
            // 焦点在无场景的环境（测试、初始化阶段）不可靠，而这条规则本来也不需要焦点——
            // 只要当前文字已经是这个值（68 与 68.00 是同一个金额），就不该改写它。
            // 规范化交给失焦时的 normalizeOnBlur，输入过程中不打断。
            boolean textAlreadyMeansThis = MoneyInput.parse(getText()).value()
                    .filter(current -> current.compareTo(now) == 0).isPresent();
            if (textAlreadyMeansThis) {
                return;
            }
            String formatted = MoneyInput.formatForInput(now);
            if (!formatted.equals(getText())) {
                setText(formatted);
                positionCaret(formatted.length());
            }
        });
        focusedProperty().addListener((observable, wasFocused, isFocused) -> {
            if (!isFocused) {
                normalizeOnBlur();
            }
        });
        // 聚焦即全选，方便直接覆盖输入（减少点击，§41）
        setOnMousePressed(event -> {
            if (!isFocused()) {
                selectAll();
            }
        });
    }

    /** 当前金额；空或非法时为空。 */
    public ObjectProperty<Money> moneyProperty() {
        return money;
    }

    public Money getMoney() {
        return money.get();
    }

    public void setMoney(Money value) {
        setText(MoneyInput.formatForInput(value));
    }

    /** 是否处于"有内容但解析失败"的状态。 */
    public ReadOnlyBooleanProperty invalidProperty() {
        return invalid.getReadOnlyProperty();
    }

    public boolean isInvalid() {
        return invalid.get();
    }

    private void updateState(String raw) {
        MoneyInput.Result result = MoneyInput.parse(raw);
        money.set(result.value().orElse(null));
        boolean hasError = result.hasError();
        invalid.set(hasError);
        if (hasError) {
            errorTip.setText(result.error().orElseThrow());
            if (!getStyleClass().contains("field-error")) {
                getStyleClass().add("field-error");
            }
        } else {
            errorTip.setText(null);
            getStyleClass().remove("field-error");
        }
    }

    /** 失焦时补齐两位小数（仅当能解析成功且写法不规范）。 */
    private void normalizeOnBlur() {
        Money current = money.get();
        if (current != null && !MoneyInput.isNormalized(getText(), current)) {
            String normalized = MoneyInput.formatForInput(current);
            setText(normalized);
            positionCaret(normalized.length());
        }
    }
}
