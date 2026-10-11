package com.billing.infra;

import java.util.List;

/**
 * 业务异常的公共基类（见 docs/DESIGN.md §15.4）。
 *
 * <p>承载"给用户看的话"与"给日志看的细节"两层内容：
 * <ul>
 *   <li>{@link #userMessage()}：已经"说人话"的文案，界面可直接展示（G-45）；</li>
 *   <li>{@code getCause()}：技术细节，只写入 error.log。</li>
 * </ul>
 *
 * <p><b>错误编号</b>：{@link #errorCode()} 形如 {@code BILL-2026-000183}，由阶段 6 的错误码分配器
 * 在抛出时注入（序号持久化在 {@code app_setting}，跨重启递增）。在此之前为 null，
 * 界面显示时按"无编号"处理——这是刻意的：宁可暂时没有编号，也不编造一个无法回溯的编号。
 */
public class AppException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String userMessage;
    private final List<String> suggestions;
    private String errorCode;

    public AppException(String userMessage) {
        this(userMessage, List.of(), null, null);
    }

    public AppException(String userMessage, Throwable cause) {
        this(userMessage, List.of(), cause, null);
    }

    public AppException(String userMessage, List<String> suggestions, Throwable cause, String errorCode) {
        super(userMessage, cause);
        this.userMessage = userMessage;
        this.suggestions = List.copyOf(suggestions);
        this.errorCode = errorCode;
    }

    /** 可直接展示给用户的文案（不含类名、SQL、堆栈）。 */
    public String userMessage() {
        return userMessage;
    }

    /** 建议动作（界面显示为"建议：…"），可为空。 */
    public List<String> suggestions() {
        return suggestions;
    }

    /** 错误编号；尚未分配时为 null。 */
    public String errorCode() {
        return errorCode;
    }

    /**
     * 由错误码分配器在抛出点设置（阶段 6 接入）。
     *
     * <p>用 setter 而非构造参数，是为了让"需要编号的地方"显式调用，而不是每个 throw 站点都要凑参数。
     */
    public AppException withErrorCode(String code) {
        this.errorCode = code;
        return this;
    }
}
