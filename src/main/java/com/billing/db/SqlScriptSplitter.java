package com.billing.db;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 把 SQL 脚本切成可逐条提交的语句，并去掉每条语句前面的注释。
 *
 * <p><b>为什么必须自己拆句</b>：实测 sqlite-jdbc 3.53.4.0 的 {@code Statement.execute(String)}
 * 在一次调用中<b>只执行第一条语句</b>（后续语句被静默忽略），因此整份脚本不能一次提交；
 * 而触发器体内含分号，也不能简单按分号切。切错的后果是<b>静默只建出一半对象</b>，没有任何异常。
 *
 * <p><b>切分规则（两条，刻意保持简单）</b>：
 * <ol>
 *   <li>不在字符串、不在注释中的分号结束语句；</li>
 *   <li><b>触发器例外</b>：以 {@code CREATE TRIGGER} 开头的语句，只在遇到<b>顶格的 {@code END;}</b>
 *       行时结束。触发体内缩进的 {@code END;}/{@code ;} 一律不结束语句。</li>
 * </ol>
 *
 * <p><b>为什么不用 BEGIN/CASE 深度计数</b>：初版用"BEGIN/CASE 加深度、END 减深度"的模型，
 * 结果连踩三个坑——① {@code BEGIN} 之后的每个缩进空格都会把同一个关键字重复计数，深度被放大
 * 十几倍；② 视图里的 {@code CASE ... END)} 中 END 后面是右括号而非分号，深度永远回不到 0；
 * ③ 字符串外的 {@code ''}（空字符串字面量）被误判为转义引号，导致其后所有分号被忽略。
 * 三条都表现为"静默少建对象"。现在的规则依赖"触发器体以顶格 END; 结束"这一书写约定，
 * 该约定由 {@code SqlScriptSplitterTest} 对真实脚本逐条断言守住。
 *
 * <p><b>书写约定</b>：SQL 资源中，触发器体的最后一行必须是顶格的 {@code END;}；
 * 触发体内不得出现顶格的行；脚本内不得包含事务控制语句（事务边界由 {@code Migrator} 控制，
 * 且 Migrator 的语句类型白名单不接受 {@code BEGIN}）。
 */
public final class SqlScriptSplitter {

    /** 触发器的起头形式（SQLite 允许 TEMP/TEMPORARY）。 */
    private static final List<String> TRIGGER_PREFIXES = List.of(
            "CREATE TRIGGER", "CREATE TEMP TRIGGER", "CREATE TEMPORARY TRIGGER");

    private static final String TRIGGER_END_LINE = "END;";

    private SqlScriptSplitter() {
    }

    /** 切分脚本。返回的每条语句都已去掉前后空白与行首注释，且不含结尾分号。 */
    public static List<String> split(String script) {
        List<String> statements = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        StringBuilder currentLine = new StringBuilder();
        boolean inString = false;
        boolean inIdentifier = false;
        boolean inLineComment = false;
        boolean inBlockComment = false;

        for (int i = 0; i < script.length(); i++) {
            char ch = script.charAt(i);
            char next = (i + 1 < script.length()) ? script.charAt(i + 1) : '\0';

            if (inLineComment) {
                current.append(ch);
                if (ch == '\n') {
                    inLineComment = false;
                    currentLine.setLength(0);
                } else {
                    currentLine.append(ch);
                }
                continue;
            }
            if (inBlockComment) {
                current.append(ch);
                if (ch == '*' && next == '/') {
                    current.append(next);
                    i++;
                    inBlockComment = false;
                }
                continue;
            }
            if (!inString && !inIdentifier) {
                if (ch == '-' && next == '-') {
                    inLineComment = true;
                    current.append(ch);
                    currentLine.append(ch);
                    continue;
                }
                if (ch == '/' && next == '*') {
                    inBlockComment = true;
                    current.append(ch);
                    currentLine.append(ch);
                    continue;
                }
            }
            if (ch == '\'' && !inIdentifier) {
                if (next == '\'') {
                    // 字符串内 = 转义引号；字符串外 = 空字符串字面量（如 IFNULL(x, '')）。
                    // 两种含义都消费两个字符且不切换状态（见类注释第 ③ 条坑）。
                    current.append(ch).append(next);
                    currentLine.append(ch).append(next);
                    i++;
                    continue;
                }
                inString = !inString;
                current.append(ch);
                currentLine.append(ch);
                continue;
            }
            if (ch == '"' && !inString) {
                inIdentifier = !inIdentifier;
                current.append(ch);
                currentLine.append(ch);
                continue;
            }

            boolean code = !inString && !inIdentifier;

            if (code && ch == ';') {
                // 注意：此刻分号尚未写入 currentLine，因此顶格 END; 的当前行内容是 "END"
                boolean endsStatement = !isTriggerStatement(current) || isTriggerEndLine(currentLine);
                if (endsStatement) {
                    addIfNotBlank(statements, current);
                    current.setLength(0);
                    currentLine.setLength(0);
                } else {
                    current.append(ch);
                    currentLine.append(ch);
                }
                continue;
            }

            current.append(ch);
            if (ch == '\n') {
                currentLine.setLength(0);
            } else {
                currentLine.append(ch);
            }
        }
        addIfNotBlank(statements, current);
        return statements;
    }

    /** 当前累积内容是否是一条触发器语句（跳过行首注释后判断）。 */
    private static boolean isTriggerStatement(StringBuilder buffer) {
        String text = stripLeadingComments(buffer.toString()).toUpperCase(Locale.ROOT);
        for (String prefix : TRIGGER_PREFIXES) {
            if (text.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 是否到达触发器体的结束行：当前行内容为顶格的 {@code END}（此刻分号还没写入）。
     *
     * <p>只 stripTrailing、不 stripLeading —— 缩进的 {@code     END;} 属于触发体内的 CASE 结尾，
     * 不能当作语句结束（否则触发器会被腰斩）。
     */
    private static boolean isTriggerEndLine(StringBuilder currentLine) {
        String line = currentLine.toString().stripTrailing();
        return line.equalsIgnoreCase("END") || line.equalsIgnoreCase(TRIGGER_END_LINE);
    }

    private static void addIfNotBlank(List<String> statements, StringBuilder buffer) {
        String statement = stripLeadingComments(buffer.toString());
        if (!statement.isEmpty()) {
            statements.add(statement);
        }
    }

    /**
     * 去掉语句前后的空白与<b>行首注释</b>。
     *
     * <p>必要性：SQL 脚本里每条语句前都有说明性注释，而语句类型白名单校验看的是第一个单词；
     * 若不去掉注释，语句会被识别成以 {@code --} 开头，校验失败而拒绝执行。
     */
    static String stripLeadingComments(String raw) {
        String text = raw.strip();
        boolean changed = true;
        while (changed && !text.isEmpty()) {
            changed = false;
            if (text.startsWith("--")) {
                int newline = text.indexOf('\n');
                text = (newline < 0) ? "" : text.substring(newline + 1).strip();
                changed = true;
            } else if (text.startsWith("/*")) {
                int end = text.indexOf("*/");
                text = (end < 0) ? "" : text.substring(end + 2).strip();
                changed = true;
            }
        }
        return text.strip();
    }
}
