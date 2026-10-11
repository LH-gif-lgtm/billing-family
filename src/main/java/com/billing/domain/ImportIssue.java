package com.billing.domain;

/**
 * 导入过程中某一行的"问题"（BR-905：必须定位到"第 N 行 + 具体原因"）。
 *
 * <p>分两级，对应两种完全不同的处理：
 * <ul>
 *   <li>{@link Severity#ERROR}：这行<b>不能导入</b>（金额看不懂、日期非法、账户不存在）；
 *       有错误行时按 BR-907 不允许直接导入；</li>
 *   <li>{@link Severity#WARNING}：这行<b>可以导入</b>但用户应当知道（文件内疑似重复、
 *       与库里已有账单疑似重复、分类回退到默认值）。警告从不阻断（G-10）。</li>
 * </ul>
 *
 * <p>行号是<b>文件里的真实行号（从 1 开始）</b>，不是从 0 开始的数组下标：
 * 用户打开 Excel 按行号就能找到那一行，中间少 1 行会让"第 18 行"变成一句废话。
 */
public record ImportIssue(int rowNumber, Severity severity, String message) {

    /** 问题的严重程度。 */
    public enum Severity {
        /** 阻断：该行不能导入。 */
        ERROR("错误"),
        /** 提示：该行仍会导入，但用户应当知晓。 */
        WARNING("警告");

        private final String label;

        Severity(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public static ImportIssue error(int rowNumber, String message) {
        return new ImportIssue(rowNumber, Severity.ERROR, message);
    }

    public static ImportIssue warning(int rowNumber, String message) {
        return new ImportIssue(rowNumber, Severity.WARNING, message);
    }

    public boolean isError() {
        return severity == Severity.ERROR;
    }

    /** 面向用户的整行描述（"第 18 行：金额格式错误（"12.3.4"）"）。 */
    public String describe() {
        return String.format("第 %d 行：%s", rowNumber, message);
    }
}
