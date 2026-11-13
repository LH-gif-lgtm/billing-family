import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.domain.TxnQuery;
import com.billing.service.ExportService;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Portable candidate export smoke: read-only CSV export from the sandbox ledger.
 * Used only by the portable acceptance script; not shipped in the product.
 * Authorization-specific export behavior is covered by the formal test suite.
 */
public final class PortableExportSmoke {
    public static void main(String[] args) throws Exception {
        AppPaths paths = AppPaths.resolve();
        try (Database database = Database.open(paths,
                AppVersion.SCHEMA_VERSION, AppVersion.VERSION)) {
            AppServices services = AppServices.create(database, paths, AppVersion.VERSION);
            ExportService.ExportResult result =
                    services.exportService().exportCsv(TxnQuery.all(), paths.exportDir());
            byte[] bytes = Files.readAllBytes(result.file());
            boolean bom = bytes.length >= 3
                    && (bytes[0] & 0xFF) == 0xEF
                    && (bytes[1] & 0xFF) == 0xBB
                    && (bytes[2] & 0xFF) == 0xBF;
            String text = Files.readString(result.file(), StandardCharsets.UTF_8);
            boolean header = text.contains("日期时间") && text.contains("金额");
            System.out.printf("EXPORT_OK rows=%d file=%s bytes=%d bom=%s header=%s%n",
                    result.rows(), result.file(), bytes.length, bom, header);
            if (result.rows() <= 0 || !bom || !header) {
                System.exit(2);
            }
        }
    }
}
