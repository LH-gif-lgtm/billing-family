package com.billing.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 迁移脚本拆句器测试。
 *
 * <p>拆句错误会造成两种严重后果：把触发器腰斩（语法错误、建库失败），或把两条语句粘成一条
 * （静默少建对象）。因此这里既有构造用例，也有<b>对真实 V1 脚本的整体断言</b>。
 */
class SqlScriptSplitterTest {

    @Test
    @DisplayName("普通语句按分号切分，且去掉结尾分号")
    void splitsSimpleStatements() {
        List<String> statements = SqlScriptSplitter.split("SELECT 1; SELECT 2;\nSELECT 3");

        assertEquals(3, statements.size());
        assertEquals("SELECT 1", statements.get(0));
        assertEquals("SELECT 3", statements.get(2));
    }

    @Test
    @DisplayName("触发器体内的分号不拆句（BEGIN...END 视为一条语句）")
    void keepsTriggerBodyTogether() {
        String script = """
                CREATE TRIGGER t AFTER INSERT ON x
                BEGIN
                    INSERT INTO log VALUES (1);
                    INSERT INTO log VALUES (2);
                END;
                SELECT 9;
                """;

        List<String> statements = SqlScriptSplitter.split(script);

        assertEquals(2, statements.size());
        assertTrue(statements.get(0).contains("INSERT INTO log VALUES (2)"));
        assertEquals("SELECT 9", statements.get(1));
    }

    @Test
    @DisplayName("触发器体内的 CASE...END 不会提前结束语句")
    void keepsCaseEndInsideTriggerBody() {
        String script = """
                CREATE TRIGGER t BEFORE INSERT ON x
                BEGIN
                    SELECT CASE
                        WHEN NEW.a IS NULL THEN RAISE(ABORT, '甲')
                        WHEN NEW.a = 0    THEN RAISE(ABORT, '乙')
                    END;
                END;
                SELECT 1;
                """;

        List<String> statements = SqlScriptSplitter.split(script);

        assertEquals(2, statements.size());
        assertTrue(statements.get(0).contains("乙"), "CASE...END 之后的内容必须仍属于触发器");
        assertTrue(statements.get(0).endsWith("END"));
    }

    @Test
    @DisplayName("字符串字面量里的分号不拆句")
    void ignoresSemicolonsInsideStrings() {
        List<String> statements = SqlScriptSplitter.split("INSERT INTO t VALUES ('a;b'); SELECT 2;");

        assertEquals(2, statements.size());
        assertTrue(statements.get(0).contains("'a;b'"));
    }

    @Test
    @DisplayName("注释里的分号不拆句；行首注释被去掉（否则语句类型白名单会误判）")
    void stripsLeadingCommentsAndIgnoresCommentSemicolons() {
        String script = """
                -- 说明：这条注释里有分号 ; 不应拆句
                -- 第二行注释
                CREATE TABLE t (id INTEGER);
                /* 块注释 ; 同样不拆句 */
                SELECT 1;
                """;

        List<String> statements = SqlScriptSplitter.split(script);

        assertEquals(2, statements.size());
        assertTrue(statements.get(0).startsWith("CREATE TABLE"), "行首注释必须被去掉");
        assertTrue(statements.get(1).startsWith("SELECT"));
    }

    @Test
    @DisplayName("只有注释的片段不产生语句")
    void dropsCommentOnlyFragments() {
        List<String> statements = SqlScriptSplitter.split("-- 只有注释\n");

        assertTrue(statements.isEmpty());
    }

    @Test
    @DisplayName("BUG-003 回归：空字符串字面量 '' 不能被当作转义引号（否则后续语句全部被吞掉）")
    void handlesEmptyStringLiteral() {
        String script = """
                CREATE TRIGGER t BEFORE INSERT ON x
                WHEN IFNULL((SELECT n FROM y WHERE id = NEW.id), '') <> NEW.n
                BEGIN
                    SELECT RAISE(ABORT, '甲');
                END;
                SELECT 1;
                INSERT INTO z VALUES ('a''b');
                """;

        List<String> statements = SqlScriptSplitter.split(script);

        assertEquals(3, statements.size(), "空字符串字面量之后的语句必须仍然能被切分出来");
        assertTrue(statements.get(0).startsWith("CREATE TRIGGER"));
        assertEquals("SELECT 1", statements.get(1));
        assertTrue(statements.get(2).contains("'a''b'"));
    }

    @Test
    @DisplayName("字符串内的双写引号（'a''b'）不会被误判为字符串结束")
    void handlesEscapedQuoteInsideString() {
        List<String> statements = SqlScriptSplitter.split("INSERT INTO t VALUES ('It''s ok'); SELECT 2;");

        assertEquals(2, statements.size());
        assertTrue(statements.get(0).contains("'It''s ok'"));
    }

    @Test
    @DisplayName("真实 V1 脚本：语句数、对象数与首关键字全部符合预期")
    void splitsRealMigrationScript() throws IOException {
        String script = readResource("/db/migration/V1__init.sql");

        List<String> statements = SqlScriptSplitter.split(script);

        long creates = statements.stream().filter(s -> s.startsWith("CREATE TABLE ")).count();
        long indexes = statements.stream().filter(s -> s.startsWith("CREATE UNIQUE INDEX ")
                || s.startsWith("CREATE INDEX ")).count();
        long triggers = statements.stream().filter(s -> s.startsWith("CREATE TRIGGER ")).count();
        long views = statements.stream().filter(s -> s.startsWith("CREATE VIEW ")).count();
        long inserts = statements.stream().filter(s -> s.startsWith("INSERT INTO ")).count();

        assertEquals(13, creates, "V1 应建 13 张表");
        assertEquals(29, indexes, "V1 应建 29 条显式索引（另有 SQLite 自动索引）");
        assertEquals(8, triggers, "V1 应有 8 条触发器语句（6 组）");
        assertEquals(2, views, "V1 应建 2 个视图");
        assertEquals(66, inserts, "V1 应插入 66 条分类种子");
        assertEquals(118, statements.size(), "V1 语句总数（13+29+8+2+66）不应变化");

        for (String statement : statements) {
            String head = statement.substring(0, Math.min(12, statement.length())).toUpperCase();
            assertTrue(head.startsWith("CREATE") || head.startsWith("INSERT"),
                    "出现未预期的语句首关键字：" + statement.substring(0, Math.min(60, statement.length())));
            assertFalse(statement.endsWith(";"), "语句不应带结尾分号");
        }
    }

    private String readResource(String path) throws IOException {
        try (InputStream in = getClass().getResourceAsStream(path)) {
            if (in == null) {
                throw new IOException("缺少资源：" + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
