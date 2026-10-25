package com.billing.importer;

import static org.junit.jupiter.api.Assertions.assertThrows;
import com.billing.infra.BusinessException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipInputStream;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ExcelSecurityRegressionTest {
    @TempDir Path temp;

    @Test
    void duplicateOoxmlEntryIsRejectedByActualImportParser() throws Exception {
        Path valid = temp.resolve("valid.xlsx");
        try (var book = new XSSFWorkbook(); var out = Files.newOutputStream(valid)) {
            var sheet = book.createSheet("合成账单");
            sheet.createRow(0).createCell(0).setCellValue("金额");
            sheet.createRow(1).createCell(0).setCellValue(10);
            book.write(out);
        }
        Path malicious = temp.resolve("duplicate.xlsx");
        try (var input = new ZipInputStream(Files.newInputStream(valid));
                var output = new ZipArchiveOutputStream(malicious)) {
            java.util.zip.ZipEntry entry;
            byte[] worksheet = null;
            while ((entry = input.getNextEntry()) != null) {
                byte[] bytes = input.readAllBytes();
                output.putArchiveEntry(new ZipArchiveEntry(entry.getName()));
                output.write(bytes);
                output.closeArchiveEntry();
                if (entry.getName().equals("xl/worksheets/sheet1.xml")) worksheet = bytes;
            }
            if (worksheet == null) throw new AssertionError("测试工作簿应有真实worksheet条目");
            output.putArchiveEntry(new ZipArchiveEntry("xl/worksheets/sheet1.xml"));
            output.write(worksheet);
            output.closeArchiveEntry();
        }
        assertThrows(BusinessException.class, () -> ExcelParser.parse(malicious, 0),
                "CVE-2025-31672: 不允许导入压缩包内重复名称而产生歧义账单数据");
    }
}
