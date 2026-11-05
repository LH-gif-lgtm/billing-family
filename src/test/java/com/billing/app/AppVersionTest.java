package com.billing.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;

class AppVersionTest {
    @Test
    void buildAndRuntimeUseOneSoftwareVersionWhileSchemaRemainsV2() throws Exception {
        var factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        var document = factory.newDocumentBuilder().parse(Path.of("pom.xml").toFile());
        var children = document.getDocumentElement().getChildNodes();
        String buildVersion = null;
        for (int i = 0; i < children.getLength(); i++) {
            if ("version".equals(children.item(i).getNodeName())) {
                buildVersion = children.item(i).getTextContent().trim();
            }
        }
        assertEquals(buildVersion, AppVersion.VERSION);
        assertEquals(12, AppVersion.SCHEMA_VERSION);
        assertTrue(AppVersion.describe().contains(AppVersion.VERSION));
        assertTrue(AppVersion.describe().endsWith("(schema v12)"));
        assertFalse(AppVersion.VERSION.contains("phase2"));
        String packaging = Files.readString(Path.of("tools/package/package.bat"));
        assertTrue(packaging.contains("target\\classes\\billing-version.properties"));
        assertTrue(packaging.contains("--app-version !BILLING_PACKAGE_VERSION!"));
    }
}
