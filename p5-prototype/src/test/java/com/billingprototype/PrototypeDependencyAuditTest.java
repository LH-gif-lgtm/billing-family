package com.billingprototype;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * R12-02b：原型依赖白名单按模块身份审计，而不是按包名放行。
 * 允许：JavaFX、JUnit、billing-inventory-intelligence（纯 JDK 共享算法）。
 * 禁止：正式 Billing 模块、SQLite/JDBC、文件/网络能力。
 */
class PrototypeDependencyAuditTest {
    private static final List<String> ALLOWED = List.of("javafx-controls", "junit-jupiter",
            "billing-inventory-intelligence");

    @Test void pomDependenciesAreWhitelisted() throws Exception {
        String pom = Files.readString(Path.of("pom.xml"));
        assertFalse(pom.contains("<groupId>com.billing</groupId>"), "不得依赖正式 Billing 模块");
        assertFalse(pom.contains("sqlite"), "不得依赖 SQLite");
        var artifacts = pom.lines().filter(line -> line.contains("<artifactId>"))
                .map(line -> line.replaceAll(".*<artifactId>", "").replaceAll("</artifactId>.*", ""))
                .filter(name -> !name.equals("p5-workbench-prototype"))
                .filter(name -> !name.equals("maven-compiler-plugin"))
                .filter(name -> !name.equals("maven-surefire-plugin"))
                .filter(name -> !name.equals("javafx-maven-plugin"))
                .distinct().toList();
        assertTrue(ALLOWED.containsAll(artifacts), "出现未审计依赖：" + artifacts);
    }

    @Test void sharedAlgorithmImportsUseOnlyTheAuditedPackage() throws Exception {
        try (var paths = Files.walk(Path.of("src/main/java"))) {
            for (var path : paths.filter(p -> p.toString().endsWith(".java")).toList()) {
                String body = Files.readString(path);
                int index = body.indexOf("com.billingmodern.");
                while (index >= 0) {
                    String tail = body.substring(index);
                    assertTrue(tail.startsWith("com.billingmodern.inventory."),
                            path + " 引用了未审计的共享包：" + tail.substring(0, Math.min(60, tail.length())));
                    index = body.indexOf("com.billingmodern.", index + 1);
                }
            }
        }
    }
}
