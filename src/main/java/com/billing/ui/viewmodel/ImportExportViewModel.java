package com.billing.ui.viewmodel;

import com.billing.domain.Account;
import com.billing.domain.Category;
import com.billing.domain.ColumnMapping;
import com.billing.domain.ImportBatch;
import com.billing.domain.ImportBatchStatus;
import com.billing.domain.ImportIssue;
import com.billing.domain.ImportPreview;
import com.billing.domain.ImportProfile;
import com.billing.domain.SourceFormat;
import com.billing.importer.TabularReaders;
import com.billing.importer.TabularSource;
import com.billing.infra.BusinessException;
import com.billing.infra.Formatters;
import com.billing.service.AccountService;
import com.billing.service.CategoryService;
import com.billing.service.ExportService;
import com.billing.service.AuthorizedExportService;
import com.billing.service.PrivilegedOperationsService;
import com.billing.service.FamilyFinanceService;
import com.billing.security.SecuritySession;
import com.billing.service.ImportService;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

/**
 * 导入导出页视图模型（P-19）。
 *
 * <h2>向导的状态都在这里</h2>
 * 五步向导（选文件 → 映射列 → 预览 → 确认 → 结果）每一步的输入与输出都放在视图模型里，
 * 因此"改一次映射就重新预览"这类交互可以用测试钉住，而不是靠手点。
 *
 * <h2>列映射的自动猜测</h2>
 * 解析出表头后按关键词猜一次映射（日期/金额/备注/分类/账户/成员/收支），
 * 用户只需要确认或修正——这一步能省掉绝大多数的手工选择，而猜错也只是多改一个下拉。
 * 猜不出来时<b>不猜</b>：宁可让用户选，也不要默默按错误的列导入。
 */
public final class ImportExportViewModel {

    /** 批次列表的一行。 */
    public record BatchRow(long id, String fileName, String createdText, String formatLabel,
                           int totalRows, int importedRows, int warningRows, String statusLabel,
                           boolean canRevert, String message, String revertReason) {
    }

    /** 档案列表的一行。 */
    public record ProfileRow(long id, String name, String formatLabel, String mappingText,
                             String updatedText) {
    }

    /** 预览里的一行（界面表格用）。 */
    public record PreviewRow(String rowNumber, String dateText, String typeLabel, String amountText,
                             String accountName, String categoryPath, String remark) {
    }

    /** 问题清单的一行。 */
    public record IssueRow(String rowText, String severityLabel, String message, boolean error) {
    }

    private final ImportService importService;
    private final ExportService exportService;
    private final AccountService accountService;
    private final CategoryService categoryService;
    private final AuthorizedExportService authorizedExport;
    private final PrivilegedOperationsService privilegedOperations;
    private final FamilyFinanceService familyFinance;
    private final SecuritySession session;

    private final ObservableList<BatchRow> batches = FXCollections.observableArrayList();
    private final ObservableList<ProfileRow> profiles = FXCollections.observableArrayList();
    private final ReadOnlyStringWrapper headerText = new ReadOnlyStringWrapper("");
    private final ReadOnlyStringWrapper parseNotes = new ReadOnlyStringWrapper("");

    // ---- 向导状态 ----
    private Path file;
    private TabularSource parsed;
    private List<String> headers = List.of();
    private ImportPreview preview;
    private ImportService.ImportResult lastResult;
    private int headerRow = TabularReaders.AUTO_HEADER_ROW;

    public ImportExportViewModel(ImportService importService, ExportService exportService,
                                 AccountService accountService, CategoryService categoryService) {
        this.importService = importService;
        this.exportService = exportService;
        this.accountService = accountService;
        this.categoryService = categoryService;
        this.authorizedExport = null;
        this.privilegedOperations = null;
        this.familyFinance = null;
        this.session = null;
    }

    public ImportExportViewModel(ImportService importService, ExportService exportService,
            AccountService accountService, CategoryService categoryService,
            AuthorizedExportService authorizedExport,
            PrivilegedOperationsService privilegedOperations,
            FamilyFinanceService familyFinance, SecuritySession session) {
        this.importService = importService;
        this.exportService = exportService;
        this.accountService = accountService;
        this.categoryService = categoryService;
        this.authorizedExport = authorizedExport;
        this.privilegedOperations = privilegedOperations;
        this.familyFinance = familyFinance;
        this.session = session;
    }

    public ObservableList<BatchRow> batches() {
        return batches;
    }

    public ObservableList<ProfileRow> profiles() {
        return profiles;
    }

    public ReadOnlyStringProperty headerTextProperty() {
        return headerText.getReadOnlyProperty();
    }

    /** 解析器给出的说明（编码、分隔符、表头行），让用户知道系统是怎么理解这个文件的。 */
    public ReadOnlyStringProperty parseNotesProperty() {
        return parseNotes.getReadOnlyProperty();
    }

    public Path file() {
        return file;
    }

    public List<String> headers() {
        return headers;
    }

    public int headerRow() {
        return headerRow;
    }

    public ImportPreview preview() {
        return preview;
    }

    public ImportService.ImportResult lastResult() {
        return lastResult;
    }

    public boolean hasPreview() {
        return preview != null;
    }

    // =====================================================================
    // 页面数据
    // =====================================================================

    public void reload() {
        batches.setAll(importService.listBatches().stream().map(ImportExportViewModel::toBatchRow)
                .toList());
        profiles.setAll(importService.listProfiles().stream().map(ImportExportViewModel::toProfileRow)
                .toList());
        long revertable = batches.stream().filter(BatchRow::canRevert).count();
        long failed = batches.stream()
                .filter(row -> row.statusLabel().equals(ImportBatchStatus.FAILED.label())).count();
        headerText.set(batches.isEmpty()
                ? "还没有导入过任何文件"
                : String.format("共 %d 次导入，其中 %d 次可以撤销%s", batches.size(), revertable,
                        failed == 0 ? "" : String.format("，%d 次失败（可查看原因）", failed)));
    }

    /** 成员身份变化时，立即清除上一位管理员的导入元数据。 */
    public void clearManagementData() {
        batches.clear();
        profiles.clear();
        headerText.set("导入记录仅家庭管理员可查看");
    }

    // =====================================================================
    // 向导：第一步 选文件
    // =====================================================================

    /** 选定文件并解析出表头（不校验任何数据）。 */
    public void selectFile(Path selected, int headerRowIndex) {
        headerRow = headerRowIndex;
        parsed = TabularReaders.parse(selected, headerRowIndex);
        file = selected;
        headers = parsed.headers();
        parseNotes.set(String.join("；", parsed.notes()));
        preview = null;
    }

    /** 重新指定表头行（用户在第二步改了"表头在第几行"）。 */
    public void reselectHeaderRow(int headerRowIndex) {
        if (file == null) {
            return;
        }
        selectFile(file, headerRowIndex);
    }

    /** 表头下拉项：有名字用名字，没名字用"第 N 列"。 */
    public List<String> headerChoices() {
        List<String> choices = new ArrayList<>();
        for (int index = 0; index < headers.size(); index++) {
            String header = headers.get(index);
            choices.add(header == null || header.isBlank()
                    ? "第 " + (index + 1) + " 列" : header);
        }
        return choices;
    }

    /**
     * 按表头关键词猜一次映射（猜不出来就不猜）。
     *
     * @param accountId 默认账户（必填）
     */
    public ColumnMapping suggestMapping(long accountId) {
        Integer date = findColumn("日期", "时间", "date", "time");
        Integer amount = findColumn("金额", "amount", "money", "value");
        Integer income = findColumn("收入", "转入", "income", "credit", "贷");
        Integer expense = findColumn("支出", "转出", "expense", "debit", "借");
        Integer type = findColumn("收支", "类型", "方向", "type");
        Integer category = findColumn("分类", "category", "类别");
        Integer account = findColumn("账户", "账号", "account");
        Integer member = findColumn("成员", "member", "人");
        Integer remark = findColumn("备注", "摘要", "说明", "remark", "memo", "note", "description");

        DateColumn resolved = resolveAmountColumns(amount, income, expense);
        return new ColumnMapping(0, date, resolved.amountColumn(), resolved.incomeColumn(),
                resolved.expenseColumn(), resolved.mode(), type, account, category, member, remark,
                null, accountId, defaultCategoryId(), null);
    }

    private record DateColumn(Integer amountColumn, Integer incomeColumn, Integer expenseColumn,
                              ColumnMapping.AmountMode mode) {
    }

    /** 只有一列金额时按"正数为支出"（记账软件的常见约定），两列则用两列模式。 */
    private static DateColumn resolveAmountColumns(Integer amount, Integer income, Integer expense) {
        if (amount == null && (income != null || expense != null)) {
            return new DateColumn(null, income, expense, ColumnMapping.AmountMode.TWO_COLUMNS);
        }
        return new DateColumn(amount, null, null,
                ColumnMapping.AmountMode.POSITIVE_MEANS_EXPENSE);
    }

    private Integer findColumn(String... keywords) {
        for (int index = 0; index < headers.size(); index++) {
            String header = headers.get(index);
            if (header == null) {
                continue;
            }
            String lower = header.strip().toLowerCase(Locale.ROOT);
            for (String keyword : keywords) {
                if (lower.contains(keyword)) {
                    return index;
                }
            }
        }
        return null;
    }

    /** 默认分类（第一个可选的支出分类）：支出必须有分类，给个默认值能让导入直接跑通。 */
    private Long defaultCategoryId() {
        List<Category> categories = categoryService.listSelectable(
                com.billing.domain.CategoryType.EXPENSE);
        return categories.isEmpty() ? null : categories.get(0).id();
    }

    // =====================================================================
    // 向导：第二步 映射 → 第三步 预览
    // =====================================================================

    /** 按当前映射重新解析并校验（可以反复调用，不写任何数据）。 */
    public ImportPreview refreshPreview(ColumnMapping mapping) {
        if (file == null) {
            throw new BusinessException("请先选择要导入的文件。", "点击「选择文件」开始。");
        }
        if (session == null) {
            throw new BusinessException("导入预览需要登录管理员身份。", "请先登录管理员账号。");
        }
        preview = importService.preview(session.requireCurrent(), file, mapping, headerRow);
        return preview;
    }

    /** 预览表格的行（最多 {@code limit} 条，避免几千行卡住界面）。 */
    public List<PreviewRow> previewRows(int limit) {
        if (preview == null) {
            return List.of();
        }
        return preview.sampleRows(limit).stream().map(row -> new PreviewRow(
                String.valueOf(row.sourceRowNumber()),
                Formatters.toDisplay(row.txnTime()),
                row.type().label(), row.amount().format(),
                accountName(row.accountId()),
                row.categoryId() == null ? "—" : safePath(row.categoryId()),
                row.remark() == null ? "" : row.remark())).toList();
    }

    /** 问题清单（错误在前，按行号排序）。 */
    public List<IssueRow> issueRows() {
        if (preview == null) {
            return List.of();
        }
        List<ImportIssue> ordered = new ArrayList<>(preview.errors());
        ordered.addAll(preview.warnings());
        return ordered.stream().map(issue -> new IssueRow(
                "第 " + issue.rowNumber() + " 行",
                issue.severity().label(), issue.message(), issue.isError())).toList();
    }

    /** 预览摘要（确认页顶部）。 */
    public String previewSummary() {
        return preview == null ? "" : preview.describe();
    }

    // =====================================================================
    // 向导：第四步 确认 → 第五步 结果
    // =====================================================================

    /** 执行导入（预快照 + 单事务）。actor 由调用方在发起时捕获并显式传入（R-P2-6 F-1）。 */
    public ImportService.ImportResult execute(com.billing.security.AccessContext actor, Long profileId) {
        if (preview == null) {
            throw new BusinessException("请先预览并确认要导入的内容。", "回到上一步重新预览。");
        }
        if (actor == null) {
            throw new BusinessException("导入需要登录管理员身份。", "请先登录管理员账号。");
        }
        lastResult = privilegedOperations == null ? importService.execute(actor, preview, profileId)
                : privilegedOperations.executeImport(actor, preview, profileId);
        reload();
        return lastResult;
    }

    /** 撤销某个批次。actor 由调用方在发起时捕获并显式传入（R-P2-6 F-1）。 */
    public String undo(com.billing.security.AccessContext actor, long batchId, String reason) {
        if (actor == null) {
            throw new BusinessException("撤销导入需要登录管理员身份。", "请先登录管理员账号。");
        }
        ImportService.RevertResult result = privilegedOperations == null
                ? importService.undoBatch(actor, batchId, reason)
                : privilegedOperations.undoImport(actor, batchId, reason);
        reload();
        return result.describe();
    }

    /** 保存当前映射为档案（供下次复用）。 */
    public String saveProfile(String name, ColumnMapping mapping) {
        if (file == null) {
            throw new BusinessException("请先选择文件，再把这次的表头映射保存为档案。");
        }
        SourceFormat format = SourceFormat.ofFileName(file.getFileName().toString());
        importService.saveProfile(name, format, mapping);
        reload();
        return String.format("已保存导入档案「%s」，下次导入同类文件可直接套用", name.strip());
    }

    /** 套用档案里的映射。 */
    public ColumnMapping mappingOf(long profileId) {
        ImportProfile profile = importService.listProfiles().stream()
                .filter(item -> item.id() == profileId)
                .findFirst()
                .orElseThrow(() -> new BusinessException("找不到这个导入档案。", "请刷新列表后重试。"));
        return importService.mappingOf(profile);
    }

    public String deleteProfile(long profileId) {
        ImportProfile profile = importService.listProfiles().stream()
                .filter(item -> item.id() == profileId).findFirst().orElse(null);
        importService.deleteProfile(profileId);
        reload();
        return profile == null ? "已删除导入档案" : "已删除导入档案「" + profile.name() + "」";
    }

    // =====================================================================
    // 导出
    // =====================================================================

    /** 导出当前筛选/范围（CSV）。actor 由调用方在发起时捕获并显式传入（F-3）。 */
    public String exportCsv(com.billing.security.AccessContext actor,
                            com.billing.domain.TxnQuery query, Path exportDir) {
        ExportService.ExportResult result = authorizedExport == null
                ? exportService.exportCsv(query, exportDir)
                : authorizedExport.exportCsv(actor, query, exportDir);
        reload();
        return result.describe();
    }

    /** 导出为 Excel。actor 由调用方在发起时捕获并显式传入（F-3）。 */
    public String exportXlsx(com.billing.security.AccessContext actor,
                             com.billing.domain.TxnQuery query, Path exportDir) {
        ExportService.ExportResult result = authorizedExport == null
                ? exportService.exportXlsx(query, exportDir)
                : authorizedExport.exportXlsx(actor, query, exportDir);
        reload();
        return result.describe();
    }

    /** 最近导出过的文件（界面显示"最近导出"，并可直接打开目录）。 */
    public List<String> recentExports(Path exportDir) {
        return ExportService.recentExports(exportDir, 8).stream()
                .map(path -> path.getFileName().toString()).toList();
    }

    // =====================================================================
    // 内部
    // =====================================================================

    /** 可选的支出分类（映射页的默认分类下拉）。 */
    public List<Category> selectableExpenseCategories() {
        return categoryService.listSelectable(com.billing.domain.CategoryType.EXPENSE);
    }

    /** 可选的账户（映射页的默认账户下拉）。 */
    public List<Account> selectableAccounts() {
        return familyFinance == null ? accountService.listActive()
                : familyFinance.accounts(session.requireCurrent(), true);
    }

    /** 全量导出用的查询（不限时间，按时间倒序）。 */
    public static com.billing.domain.TxnQuery allQuery() {
        return com.billing.domain.TxnQuery.builder()
                .includeVoided(true)
                .sort(com.billing.domain.TxnQuery.SortField.TIME, true)
                .pageSize(com.billing.domain.TxnQuery.MAX_PAGE_SIZE)
                .build();
    }

    /** 某个月的导出查询。 */
    public static com.billing.domain.TxnQuery monthQuery(LocalDate anyDayInMonth) {
        return ExportService.monthQuery(anyDayInMonth, null, true);
    }

    private String accountName(long accountId) {
        return accountService.list().stream()
                .filter(account -> account.id() == accountId)
                .map(Account::name)
                .findFirst()
                .orElse("（账户已删除）");
    }

    private String safePath(long categoryId) {
        try {
            return categoryService.pathOf(categoryId);
        } catch (RuntimeException e) {
            return "（分类已删除）";
        }
    }

    private static BatchRow toBatchRow(ImportBatch batch) {
        return new BatchRow(batch.id(), batch.fileName(),
                Formatters.toDisplay(batch.finishedAt() == null ? batch.createdAt() : batch.finishedAt()),
                batch.sourceFormat().label(), batch.totalRows(), batch.importedRows(),
                batch.warningRows(), batch.status().label(), batch.canRevert(),
                batch.message() == null ? "" : batch.message(),
                batch.revertReason() == null ? "" : batch.revertReason());
    }

    private static ProfileRow toProfileRow(ImportProfile profile) {
        return new ProfileRow(profile.id(), profile.name(), profile.sourceFormat().label(),
                profile.mappingJson(), Formatters.toDisplay(profile.updatedAt()));
    }
}
