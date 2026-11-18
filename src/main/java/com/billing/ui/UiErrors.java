package com.billing.ui;

import com.billing.app.AppContext;
import com.billing.db.DbException;
import com.billing.infra.AppException;
import com.billing.infra.BusinessException;
import com.billing.infra.ErrorCodes;
import com.billing.infra.ValidationException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.List;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.TextArea;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.stage.Window;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 界面的唯一错误出口（G-45 / DESIGN §15.4）。
 *
 * <p>用户绝不能看到堆栈、SQL 或异常类名。因此所有失败都必须经过这里，产出四段式信息：
 * <pre>
 *   操作失败
 *
 *   &lt;发生了什么&gt;           例：无法保存这笔账单。
 *   &lt;数据是否被修改&gt;       例：数据没有被修改。
 *   &lt;建议怎么办&gt;           例：请稍后重试；若反复出现，请到「数据安全」做一次检查。
 *
 *   错误编号：BILL-2026-000183     [复制错误编号] [查看日志] [关闭]
 * </pre>
 * 错误编号与 {@code logs/error.log} 中的完整堆栈一一对应：用户说编号，支持人员查日志，
 * 这条闭环是"用户看不懂技术细节"与"开发者需要技术细节"之间的唯一桥梁。
 *
 * <p>文案拼装逻辑（{@link #describe}）是纯函数，因此可以被测试——否则"界面上是否泄露了堆栈"
 * 只能靠人工检查。
 */
public final class UiErrors {

    private static final Logger log = LoggerFactory.getLogger(UiErrors.class);

    private UiErrors() {
    }

    /** 展示错误对话框；编号、日志、文案都在这里统一处理。 */
    public static void show(Window owner, Throwable failure) {
        String errorCode = nextErrorCode();
        logError(errorCode, failure);

        String message = describe(failure, errorCode);
        // 完整堆栈只写入日志；对话框里不出现任何技术细节
        log.debug("错误对话框内容：\n{}", message);

        Alert alert = new Alert(Alert.AlertType.ERROR);
        if (owner != null && owner.getScene() != null) {
            alert.initOwner(owner);
        }
        alert.setTitle("操作失败");
        alert.setHeaderText(headerOf(failure));

        TextArea area = new TextArea(message);
        area.setEditable(false);
        area.setWrapText(true);
        area.setPrefRowCount(10);
        alert.getDialogPane().setContent(area);
        com.billing.ui.shell.ThemeManager.applyDialogSize(alert.getDialogPane(), 720, 320);

        ButtonType copy = new ButtonType("复制错误编号", ButtonBar.ButtonData.LEFT);
        ButtonType viewLog = new ButtonType("查看日志", ButtonBar.ButtonData.LEFT);
        alert.getButtonTypes().setAll(copy, viewLog,
                new ButtonType("关闭", ButtonBar.ButtonData.CANCEL_CLOSE));
        alert.showAndWait().ifPresent(button -> {
            if (button == copy) {
                copyToClipboard(errorCode);
            } else if (button == viewLog) {
                openLogDirectory(owner);
            }
        });
    }

    /**
     * 拼装给用户看的四段式说明（纯函数，便于测试"不含技术细节"）。
     *
     * @param failure   失败原因；非业务异常会被翻译成"未预期的问题"
     * @param errorCode 已分配的错误编号；为空表示未分配
     */
    public static String describe(Throwable failure, String errorCode) {
        StringBuilder builder = new StringBuilder();
        if (failure instanceof AppException appFailure) {
            builder.append(appFailure.userMessage());
            builder.append('\n');
            builder.append(dataStateNote(appFailure));
            List<String> suggestions = appFailure.suggestions();
            if (!suggestions.isEmpty()) {
                builder.append("\n建议：\n");
                for (String suggestion : suggestions) {
                    builder.append("· ").append(suggestion).append('\n');
                }
            } else {
                builder.append("\n建议：若反复出现，请到「数据安全」执行一次数据库检查。\n");
            }
            if (appFailure instanceof ValidationException validation) {
                builder.append("\n需要修改的字段：\n");
                for (ValidationException.FieldError error : validation.fieldErrors()) {
                    builder.append(String.format("· %s：%s%n", fieldLabel(error.field()), error.message()));
                }
            }
        } else {
            builder.append("程序遇到了一个未预期的问题。\n");
            builder.append("如果这次操作涉及保存，数据应当没有被修改；"
                    + "建议到「数据安全」做一次数据库检查确认。\n");
        }
        if (errorCode != null && !errorCode.isBlank()) {
            builder.append("\n错误编号：").append(errorCode);
            builder.append("\n（该编号可用于在日志中定位这一次失败的完整记录）");
        }
        return builder.toString();
    }

    /**
     * 只取"用户看得懂的那一句话"，不分配错误编号、不写日志。
     *
     * <p>用于<b>对话框保持打开</b>的场景：用户填的内容有问题时，把原因显示在对话框里让他接着改，
     * 比关掉对话框再弹一个错误提示更省事（重新打开还要再填一遍）。
     * 完整的技术细节仍然走 {@link #show}，该记的日志一条不少。
     */
    public static String userMessageOf(Throwable failure) {
        if (failure instanceof AppException appFailure) {
            List<String> suggestions = appFailure.suggestions();
            return appFailure.userMessage() + (suggestions.isEmpty() ? "" : "\n" + suggestions.get(0));
        }
        return "程序遇到了一个未预期的问题，数据应当没有被修改。若反复出现，请到「数据安全」做一次检查。";
    }

    /** 数据是否被修改：校验与业务拒绝从未写库，数据库异常默认已回滚。 */
    private static String dataStateNote(AppException failure) {
        if (failure instanceof ValidationException || failure instanceof BusinessException) {
            return "数据没有被修改。";
        }
        if (failure instanceof DbException dbFailure) {
            return dbFailure.isDataUnchanged() ? "数据没有被修改。" : "数据可能已被部分修改，请检查。";
        }
        return "数据没有被修改。";
    }

    private static String headerOf(Throwable failure) {
        if (failure instanceof ValidationException) {
            return "有几处内容需要修改";
        }
        if (failure instanceof BusinessException) {
            return "这个操作现在不能完成";
        }
        return "操作失败";
    }

    /** 字段名 → 界面上的说法（把内部字段名翻译成用户看得懂的位置）。 */
    static String fieldLabel(String field) {
        return switch (field) {
            case "name" -> "名称";
            case "remark" -> "备注";
            case "amount" -> "金额";
            case "time" -> "时间";
            case "type" -> "类型";
            case "category" -> "分类";
            case "account" -> "账户";
            case "targetAccount" -> "转入账户";
            case "member" -> "成员";
            case "initialBalance" -> "初始余额";
            case "actualBalance" -> "实际余额";
            case "voidReason" -> "作废原因";
            default -> "该字段";
        };
    }

    /** 分配错误编号；上下文未就绪时返回 null（绝不让"报错"本身失败）。 */
    private static String nextErrorCode() {
        try {
            ErrorCodes codes = AppContext.current().services().errorCodes();
            return codes.next();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 完整堆栈只进日志，不进界面。 */
    private static void logError(String errorCode, Throwable failure) {
        StringWriter stack = new StringWriter();
        failure.printStackTrace(new PrintWriter(stack));
        log.error("操作失败（错误编号 {}）：{}", errorCode, failure.toString());
        log.error("完整堆栈：\n{}", stack);
    }

    private static void copyToClipboard(String errorCode) {
        ClipboardContent content = new ClipboardContent();
        content.putString(errorCode);
        Clipboard.getSystemClipboard().setContent(content);
    }

    private static void openLogDirectory(Window owner) {
        try {
            com.billing.infra.OsIntegration.openDirectory(AppContext.current().paths().logDir());
        } catch (RuntimeException e) {
            log.warn("打开日志目录失败：{}", e.getMessage());
        }
    }
}
