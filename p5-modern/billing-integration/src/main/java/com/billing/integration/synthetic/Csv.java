package com.billing.integration.synthetic;

import java.util.List;

/** RFC 4180 风格 CSV 转义：逗号、引号、换行不得破坏列结构。 */
public final class Csv {
    private Csv() {}

    public static String line(List<String> fields) {
        var result = new StringBuilder();
        for (int index = 0; index < fields.size(); index++) {
            if (index > 0) result.append(',');
            result.append(escape(fields.get(index)));
        }
        return result.toString();
    }

    public static String escape(String value) {
        if (value == null) return "";
        var safe = value;
        if (!safe.isEmpty() && "=+@\t\r".indexOf(safe.charAt(0)) >= 0) {
            safe = "'" + safe;
        }
        if (safe.indexOf(',') < 0 && safe.indexOf('"') < 0
                && safe.indexOf('\n') < 0 && safe.indexOf('\r') < 0) {
            return safe;
        }
        return '"' + safe.replace("\"", "\"\"") + '"';
    }
}
