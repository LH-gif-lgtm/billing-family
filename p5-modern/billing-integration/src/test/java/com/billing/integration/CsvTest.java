package com.billing.integration;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.integration.synthetic.Csv;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 报表/凭证导出 CSV 转义：逗号、引号、换行不得破坏列结构。 */
class CsvTest {
    @Test void plainFieldsRemainUnquoted() {
        assertEquals("a,b", Csv.line(List.of("a", "b")));
        assertEquals("", Csv.escape(null));
    }

    @Test void commasAndQuotesAreEscaped() {
        assertEquals("\"a,b\"", Csv.escape("a,b"));
        assertEquals("\"a\"\"b\"", Csv.escape("a\"b"));
        assertEquals("a,\"b,c\",d", Csv.line(List.of("a", "b,c", "d")));
    }

    @Test void lineBreaksAreQuoted() {
        assertEquals("\"a\nb\"", Csv.escape("a\nb"));
        assertEquals("\"a\rb\"", Csv.escape("a\rb"));
    }

    @Test void formulaPrefixesAreNeutralizedButNegativeNumbersAreNot() {
        assertEquals("'=1+1", Csv.escape("=1+1"));
        assertEquals("'+cmd", Csv.escape("+cmd"));
        assertEquals("'@SUM(A1)", Csv.escape("@SUM(A1)"));
        assertEquals("-12.30", Csv.escape("-12.30"));
    }
}
