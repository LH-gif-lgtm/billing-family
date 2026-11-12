package com.billingmodern.inventory;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/** R12-02b 负向隔离：共享算法模块不得引入数据库、正式业务、JavaFX、文件或网络。 */
class ModuleIsolationTest {
    private static final List<String> FORBIDDEN = List.of("java.sql", "javax.sql", "javafx",
            "com.billing.", "java.nio.file", "java.net", "HttpClient", "Socket", "ProcessBuilder",
            "LOCALAPPDATA", "billing.db");

    @Test void mainSourcesContainNoForbiddenCapabilities() throws Exception {
        assertTrue(Files.isDirectory(Path.of("src/main/java")));
        try (var paths = Files.walk(Path.of("src/main/java"))) {
            for (var path : paths.filter(p -> p.toString().endsWith(".java")).toList()) {
                String body = Files.readString(path);
                for (String forbidden : FORBIDDEN) {
                    assertFalse(body.contains(forbidden), path + " 含禁止能力：" + forbidden);
                }
            }
        }
    }

    @Test void pomDependsOnlyOnJUnitForTests() throws Exception {
        String pom = Files.readString(Path.of("pom.xml"));
        assertEquals(1, pom.split("<dependency>", -1).length - 1, "共享模块只允许 JUnit 一个依赖");
        assertTrue(pom.contains("junit-jupiter"));
        assertFalse(pom.contains("sqlite"));
        assertFalse(pom.contains("javafx"));
        assertFalse(pom.contains("<groupId>com.billing</groupId>"));
    }
}
