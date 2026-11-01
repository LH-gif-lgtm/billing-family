package com.billing.service;

import com.billing.db.TxManager;
import com.billing.domain.Account;
import com.billing.domain.AuditAction;
import com.billing.domain.AuditLog;
import com.billing.domain.Category;
import com.billing.domain.ColumnMapping;
import com.billing.domain.DataVisibility;
import com.billing.domain.ImportBatch;
import com.billing.domain.ImportBatchStatus;
import com.billing.domain.ImportIssue;
import com.billing.domain.ImportPreview;
import com.billing.domain.ImportProfile;
import com.billing.domain.Member;
import com.billing.domain.ParsedTxn;
import com.billing.domain.SecuredResourceType;
import com.billing.domain.SourceFormat;
import com.billing.domain.TxnType;
import com.billing.importer.RowValues;
import com.billing.importer.TabularReaders;
import com.billing.importer.TabularRow;
import com.billing.importer.TabularSource;
import com.billing.infra.BusinessException;
import com.billing.infra.Formatters;
import com.billing.infra.Json;
import com.billing.repository.CategoryRepository;
import com.billing.repository.FamilySecurityRepository;
import com.billing.repository.ImportBatchRepository;
import com.billing.repository.ImportProfileRepository;
import com.billing.repository.MemberRepository;
import com.billing.repository.TxnRepository;
import com.billing.security.AccessContext;
import com.billing.security.AccessControlService;
import com.billing.security.AccessDeniedException;
import com.billing.security.AuthenticationService;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 导入业务（BR-901 ~ BR-915）。
 *
 * <h2>流程一步都不能省（BR-902）</h2>
 * <pre>
 *   解析 → 校验 → 预览（有效/警告/错误 + 逐行原因）→ 自动预快照 → 用户确认 → 单事务导入 → 批次留痕
 * </pre>
 * 明确禁止"选文件即写库"：导入会一次性写进几百笔账单，用户必须有机会在写库<b>之前</b>看到
 * 系统是怎么理解他那个文件的（尤其是金额的正负方向与日期）。预览页就是那道闸门。
 *
 * <h2>单事务（BR-903）</h2>
 * 整批账单在一个事务里写入：中途任何一笔失败，全部回滚，数据库里不会留下"导了一半"的状态。
 * 批次记录本身<b>另起事务</b>更新——因为主事务回滚后，那条 {@code RUNNING} 记录必须被改成
 * {@code FAILED} 才对得上事实（"失败也要留痕"）。
 *
 * <h2>关于逐行审计</h2>
 * 一次导入是<b>一个用户动作</b>，因此只写一条 {@code IMPORT} 审计（含文件指纹与行数），
 * 而不是一千笔账单写一千条审计——后者会让操作日志彻底没法看。
 * 每笔账单本身带 {@code import_batch_id}，顺着批次就能找到文件名、时间与这次操作，
 * 追溯链是完整的。
 */
public final class ImportService {

    private static final Logger log = LoggerFactory.getLogger(ImportService.class);

    /** 疑似重复的时间窗（与 G-09 同口径：±1 天）。 */
    private static final int DUPLICATE_WINDOW_HOURS = 24;

    /** 备注相似度阈值（与 G-09 的默认设置一致；导入时不再读设置，避免同一份文件两次结果不同）。 */
    private static final int DUPLICATE_SIMILARITY = 60;

    /** 预览页最多展示的样例行数。 */
    public static final int PREVIEW_SAMPLE_ROWS = 50;

    private final ImportBatchRepository batches;
    private final ImportProfileRepository profiles;
    private final TxnRepository txns;
    private final CategoryRepository categories;
    private final MemberRepository members;
    private final TransactionService transactionService;
    private final TxManager transactions;
    private final AuditService audit;
    private final SafetySnapshotService snapshots;
    private final FamilyFinanceService familyFinance;
    private final AccessControlService accessControl;
    private final FamilySecurityRepository securityRepository;
    private final AuthenticationService authentication;
    private final Clock clock;

    public ImportService(ImportBatchRepository batches, ImportProfileRepository profiles,
                         TxnRepository txns, CategoryRepository categories,
                         MemberRepository members, TransactionService transactionService,
                         TxManager transactions, AuditService audit, SafetySnapshotService snapshots,
                         FamilyFinanceService familyFinance, AccessControlService accessControl,
                         FamilySecurityRepository securityRepository, AuthenticationService authentication,
                         Clock clock) {
        this.batches = batches;
        this.profiles = profiles;
        this.txns = txns;
        this.categories = categories;
        this.members = members;
        this.transactionService = transactionService;
        this.transactions = transactions;
        this.audit = audit;
        this.snapshots = snapshots;
        this.familyFinance = familyFinance;
        this.accessControl = accessControl;
        this.securityRepository = securityRepository;
        this.authentication = authentication;
        this.clock = java.util.Objects.requireNonNull(clock, "clock");
    }

    // =====================================================================
    // 第一步：解析 + 校验 + 预览（不写任何数据）
    // =====================================================================

    /**
     * 解析文件并按映射校验，产出预览。
     *
     * <p>本方法<b>绝不写库</b>——预览可以随便重来，用户改一次映射就重算一次。
     */
    public ImportPreview preview(AccessContext actor, Path file, ColumnMapping mapping) {
        return preview(actor, file, mapping, TabularReaders.AUTO_HEADER_ROW);
    }

    /**
     * 预览必须以 actor 可见账户为解析范围。
     *
     * <p>文件里的“账户”列是用户可控文本，不能成为绕过资源可见性的入口。账户不存在、
     * 已停用或当前身份无权使用时，沿用既有 BR-906 的“回退默认账户 + 警告”策略；
     * 默认账户本身仍会经过可用性校验。写入阶段还会再次校验，避免预览结果被篡改。
     */
    public ImportPreview preview(AccessContext actor, Path file, ColumnMapping mapping,
            int headerRow) {
        java.util.Objects.requireNonNull(actor, "actor");
        authentication.requireAdmin(actor);
        mapping.requireComplete();
        TabularSource source = TabularReaders.parse(file, headerRow);
        List<ImportIssue> issues = new ArrayList<>();
        List<ParsedTxn> parsed = new ArrayList<>();

        Map<Long, Account> accountById = indexAccounts(actor);
        Map<String, Account> accountByName = indexAccountsByName(accountById.values());
        Map<Long, Category> categoryById = indexCategories();
        Map<String, Category> categoryByName = indexCategoriesByName(categoryById.values());
        Map<Long, Member> memberById = indexMembers();
        Map<String, Member> memberByName = indexMembersByName(memberById.values());

        for (TabularRow row : source.rows()) {
            if (row.isBlank()) {
                continue;
            }
            parseRow(row, mapping, accountById, accountByName, categoryById, categoryByName,
                    memberById, memberByName, parsed, issues);
        }

        List<ImportIssue> withDuplicates = detectDuplicates(parsed, issues);
        String sha256 = sha256Of(file);
        ImportPreview preview = new ImportPreview(file.getFileName().toString(), file.toString(),
                sha256, source.format(), source.rows().size(), parsed, withDuplicates,
                source.headers());
        log.info("导入预览完成：有效 {} 行", preview.validCount());
        return preview;
    }

    /** 解析并校验一行；成功则加入 parsed，失败则把原因写进 issues。 */
    private void parseRow(TabularRow row, ColumnMapping mapping, Map<Long, Account> accountById,
                          Map<String, Account> accountByName, Map<Long, Category> categoryById,
                          Map<String, Category> categoryByName, Map<Long, Member> memberById,
                          Map<String, Member> memberByName, List<ParsedTxn> parsed,
                          List<ImportIssue> issues) {
        int rowNumber = row.rowNumber();

        RowValues.DateResult date = RowValues.parseDate(row.cell(mapping.dateColumn()),
                mapping.dateFormat());
        if (!date.isOk()) {
            issues.add(ImportIssue.error(rowNumber, date.error()));
            return;
        }
        LocalDateTime txnTime = date.value();

        RowValues.AmountResult resolved = resolveAmount(row, mapping, rowNumber, issues);
        if (resolved == null) {
            return;
        }

        Account account = resolveAccount(row, mapping, rowNumber, issues, accountById, accountByName);
        if (account == null) {
            return;
        }
        Category category = resolveCategory(row, mapping, rowNumber, issues, categoryById,
                categoryByName);
        Member member = resolveMember(row, mapping, rowNumber, issues, memberById, memberByName);
        String remark = mapping.remarkColumn() == null ? null : row.cell(mapping.remarkColumn());

        if (resolved.type() == TxnType.EXPENSE && category == null) {
            issues.add(ImportIssue.error(rowNumber,
                    "支出账单必须有分类（可以在映射里指定一个默认分类）"));
            return;
        }
        parsed.add(new ParsedTxn(rowNumber, resolved.type(), resolved.amount(), account.id(),
                category == null ? null : category.id(),
                member == null ? null : member.id(), txnTime,
                remark == null || remark.isBlank() ? null : remark.strip()));
    }

    /** 金额与方向（BR-905：看不懂的写法要带出原文）。 */
    private RowValues.AmountResult resolveAmount(TabularRow row, ColumnMapping mapping, int rowNumber,
                                                 List<ImportIssue> issues) {
        try {
            com.billing.domain.Money amount = mapping.amountColumn() == null ? null
                    : RowValues.parseAmount(row.cell(mapping.amountColumn()));
            com.billing.domain.Money income = mapping.incomeColumn() == null ? null
                    : RowValues.parseAmount(row.cell(mapping.incomeColumn()));
            com.billing.domain.Money expense = mapping.expenseColumn() == null ? null
                    : RowValues.parseAmount(row.cell(mapping.expenseColumn()));
            String typeLabel = mapping.typeColumn() == null ? null : row.cell(mapping.typeColumn());

            RowValues.AmountResult result = RowValues.resolveAmount(typeLabel, amount, income, expense,
                    mapping.amountMode());
            if (result == null) {
                issues.add(ImportIssue.error(rowNumber, describeAmountProblem(row, mapping)));
            }
            return result;
        } catch (RuntimeException e) {
            // Money.parse 的失败信息已经带了原文，直接用它，不要再套一层
            issues.add(ImportIssue.error(rowNumber, describeAmountProblem(row, mapping)));
            return null;
        }
    }

    private String describeAmountProblem(TabularRow row, ColumnMapping mapping) {
        if (mapping.amountMode() == ColumnMapping.AmountMode.TWO_COLUMNS) {
            return String.format("收入列与支出列里没有可识别的金额（收入「%s」，支出「%s」）",
                    mapping.incomeColumn() == null ? "—" : row.cell(mapping.incomeColumn()),
                    mapping.expenseColumn() == null ? "—" : row.cell(mapping.expenseColumn()));
        }
        return String.format("金额格式错误（「%s」）", row.cell(mapping.amountColumn()));
    }

    /** 账户：优先用行里的名字，找不到或没映射就用默认账户（并提示，BR-906）。 */
    private Account resolveAccount(TabularRow row, ColumnMapping mapping, int rowNumber,
                                   List<ImportIssue> issues, Map<Long, Account> accountById,
                                   Map<String, Account> accountByName) {
        if (mapping.accountColumn() != null) {
            String name = row.cell(mapping.accountColumn());
            if (!name.isEmpty()) {
                Account found = accountByName.get(name.toLowerCase(Locale.ROOT));
                if (found != null) {
                    return found;
                }
                issues.add(ImportIssue.warning(rowNumber,
                        String.format("找不到可用账户「%s」（不存在、已停用或当前身份无权使用），已使用默认账户", name)));
                return requireUsableAccount(accountById.get(mapping.defaultAccountId()), rowNumber,
                        issues);
            }
        }
        return requireUsableAccount(accountById.get(mapping.defaultAccountId()), rowNumber, issues);
    }

    /**
     * 兜底账户必须是"能用于新记账"的。
     *
     * <p>名字索引里已经滤掉了停用账户，但**映射里的默认账户**是按 id 取的（见 indexAccounts），
     * 它可能在映射保存之后被停用。不检查的话，整批账单会全部写进一个已停用的账户——
     * 而这正是"停用"要防止的事（G-25）。这里返回 null 会让该行变成错误行、不进入导入。
     */
    private Account requireUsableAccount(Account account, int rowNumber, List<ImportIssue> issues) {
        if (account == null) {
            issues.add(ImportIssue.error(rowNumber,
                    "默认账户不存在（可能已被删除），请在映射里重新选择一个账户"));
            return null;
        }
        if (!account.isSelectable()) {
            issues.add(ImportIssue.error(rowNumber, String.format(
                    "默认账户「%s」已停用，不能用于新记账，请在映射里重新选择", account.name())));
            return null;
        }
        return account;
    }

    /** 分类：优先用行里的名字（支出必须有分类），找不到时回退到默认分类并提示（BR-906）。 */
    private Category resolveCategory(TabularRow row, ColumnMapping mapping, int rowNumber,
                                     List<ImportIssue> issues, Map<Long, Category> categoryById,
                                     Map<String, Category> categoryByName) {
        Category fallback = mapping.defaultCategoryId() == null ? null
                : categoryById.get(mapping.defaultCategoryId());
        if (mapping.categoryColumn() == null) {
            return fallback;
        }
        String raw = row.cell(mapping.categoryColumn());
        if (raw.isEmpty()) {
            return fallback;
        }
        // 支持"餐饮 / 买菜"与"买菜"两种写法：路径写法在层级分类里更明确
        for (String candidate : categoryLookupKeys(raw)) {
            Category found = categoryByName.get(candidate);
            if (found != null) {
                return found;
            }
        }
        Category parent = categoryByName.get(raw.toLowerCase(Locale.ROOT));
        if (parent != null) {
            return parent;
        }
        if (fallback != null && fallback.isSelectable()) {
            issues.add(ImportIssue.warning(rowNumber,
                    String.format("找不到可用分类「%s」（不存在或已停用），已使用默认分类「%s」",
                            raw, fallback.name())));
            return fallback;
        }
        if (fallback != null) {
            issues.add(ImportIssue.error(rowNumber,
                    String.format("默认分类「%s」已停用，不能用于新记账，请在映射里重新选择",
                            fallback.name())));
            return null;
        }
        issues.add(ImportIssue.error(rowNumber,
                String.format("找不到可用分类「%s」（不存在或已停用；可以在映射里指定一个默认分类）",
                        raw)));
        return null;
    }

    /** 分类名可能的写法：完整路径、最后一段、原名。 */
    private static List<String> categoryLookupKeys(String raw) {
        String value = raw.strip();
        List<String> keys = new ArrayList<>();
        keys.add(value.toLowerCase(Locale.ROOT));
        for (String separator : List.of("/", "\\", ">", "→", "-")) {
            if (value.contains(separator)) {
                String last = value.substring(value.lastIndexOf(separator) + separator.length()).strip();
                if (!last.isEmpty()) {
                    keys.add(last.toLowerCase(Locale.ROOT));
                }
            }
        }
        return keys;
    }

    private Member resolveMember(TabularRow row, ColumnMapping mapping, int rowNumber,
                                 List<ImportIssue> issues, Map<Long, Member> memberById,
                                 Map<String, Member> memberByName) {
        if (mapping.memberColumn() == null) {
            return usableMember(mapping.defaultMemberId(), memberById);
        }
        String name = row.cell(mapping.memberColumn());
        if (name.isEmpty()) {
            return usableMember(mapping.defaultMemberId(), memberById);
        }
        Member found = memberByName.get(name.toLowerCase(Locale.ROOT));
        if (found != null) {
            return found;
        }
        issues.add(ImportIssue.warning(rowNumber,
                String.format("找不到可用成员「%s」（不存在或已停用），这一行不指定成员", name)));
        return null;
    }

    /** 按 id 取成员，且必须是可用的；停用时这一行不指定成员（成员本来就是可选项，不阻断整行）。 */
    private static Member usableMember(Long memberId, Map<Long, Member> memberById) {
        Member member = memberId == null ? null : memberById.get(memberId);
        return member != null && member.isSelectable() ? member : null;
    }

    // =====================================================================
    // 重复检测（BR-909 文件内、BR-910 与库中）
    // =====================================================================

    private List<ImportIssue> detectDuplicates(List<ParsedTxn> parsed, List<ImportIssue> issues) {
        List<ImportIssue> all = new ArrayList<>(issues);
        Set<Integer> flagged = new LinkedHashSet<>();

        // 文件内重复（BR-909）：同日期 + 同类型 + 同金额 + 同账户 + 同备注
        Map<String, Integer> seen = new LinkedHashMap<>();
        for (ParsedTxn txn : parsed) {
            Integer previous = seen.putIfAbsent(txn.duplicateKey(), txn.sourceRowNumber());
            if (previous != null && flagged.add(txn.sourceRowNumber())) {
                all.add(ImportIssue.warning(txn.sourceRowNumber(),
                        String.format("与第 %d 行重复（同日期、同金额、同账户、同备注）", previous)));
            }
        }

        // 与库中已有账单重复（BR-910，与 G-09 同口径）
        if (!parsed.isEmpty()) {
            LocalDate from = parsed.stream().map(txn -> txn.txnTime().toLocalDate())
                    .min(LocalDate::compareTo).orElseThrow();
            LocalDate to = parsed.stream().map(txn -> txn.txnTime().toLocalDate())
                    .max(LocalDate::compareTo).orElseThrow();
            List<TxnRepository.DuplicateCandidate> existing = txns.findDuplicateCandidates(
                    from.minusDays(1), to.plusDays(1));
            for (ParsedTxn txn : parsed) {
                Optional<TxnRepository.DuplicateCandidate> match = existing.stream()
                        .filter(candidate -> matchesExisting(txn, candidate))
                        .findFirst();
                if (match.isPresent() && flagged.add(txn.sourceRowNumber())) {
                    all.add(ImportIssue.warning(txn.sourceRowNumber(),
                            String.format("账本里已经有一笔很像的账单：%s %s%s",
                                    Formatters.toDisplay(match.get().txnTime()),
                                    com.billing.domain.Money.ofMinor(match.get().amountMinor()).format(),
                                    match.get().remark() == null ? "" : "「" + match.get().remark() + "」")));
                }
            }
        }
        return all;
    }

    /** 与 G-09 同一套判断：同账户 + 同类型 + 同金额 + 时间窗内 + 备注相似。 */
    private static boolean matchesExisting(ParsedTxn txn, TxnRepository.DuplicateCandidate candidate) {
        if (candidate.accountId() != txn.accountId() || candidate.type() != txn.type()
                || candidate.amountMinor() != txn.amount().toMinor() || candidate.txnTime() == null) {
            return false;
        }
        long hours = Math.abs(java.time.Duration.between(candidate.txnTime(), txn.txnTime()).toHours());
        if (hours > DUPLICATE_WINDOW_HOURS) {
            return false;
        }
        double similarity = TransactionService.remarkSimilarity(txn.remark(), candidate.remark());
        return similarity * 100 >= DUPLICATE_SIMILARITY;
    }

    // =====================================================================
    // 第二步：执行导入（预快照 + 单事务 + 批次留痕）
    // =====================================================================

    /**
     * 执行导入。
     *
     * <p>顺序是有讲究的：<b>先做预快照</b>（失败则整个操作中止，G-32），
     * 再在<b>一个事务</b>里写批次、写账单、更新批次状态。
     */
    public ImportResult execute(AccessContext actor, ImportPreview preview, Long profileId) {
        java.util.Objects.requireNonNull(actor, "actor");
        authentication.requireAdmin(actor);
        authentication.requireRecentVerification(actor);
        if (!preview.canImport()) {
            throw new BusinessException(preview.blockedReason(),
                    "请修正文件后重新导入；如果只是个别行有问题，可以先把那些行处理掉再导入。");
        }
        if (!actor.role().canWrite()) {
            throw new AccessDeniedException();
        }
        Optional<ImportBatch> previous = preview.fileSha256() == null ? Optional.empty()
                : batches.findLatestBySha256(preview.fileSha256());
        LocalDate minDate = preview.importableRows().stream().map(row -> row.txnTime().toLocalDate())
                .min(LocalDate::compareTo).orElse(LocalDate.now(clock));
        LocalDate maxDate = preview.importableRows().stream().map(row -> row.txnTime().toLocalDate())
                .max(LocalDate::compareTo).orElse(LocalDate.now(clock));

        Path snapshot = snapshots.beforeOperation("IMPORT");
        ImportBatch batch = ImportBatch.running(preview.fileName(), preview.filePath(),
                preview.fileSha256(), preview.sourceFormat(), profileId, preview.totalRows());

        try {
            long batchId = transactions.inTransaction(() -> {
                long id = batches.insert(batch);
                // 预览结果可能被构造/篡改；写入前逐行重新确认账户可见性，不能只依赖 UI。
                // 放在批次插入之后：失败时仍由 recordFailure 留下 FAILED 批次，但事务整体回滚。
                for (ParsedTxn row : preview.importableRows()) {
                    accessControl.requireView(actor, SecuredResourceType.ACCOUNT, row.accountId());
                }
                List<Long> txnIds = transactionService.importRows(preview.importableRows(), id);
                if (txnIds.size() != preview.importableRows().size()) {
                    throw new BusinessException("导入账单数量与预览不一致。",
                            "本次导入已回滚，账本没有被修改；请重新预览后再试。");
                }
                // 每笔导入账单必须有资源归属，否则授权查询（列表/报表/导出/智能）看不到它。
                // owner 取本次操作的 actor；可见性由账户可见性决定：家庭账户→FAMILY，
                // 其他账户→PRIVATE（与手工记账在家庭/个人账户上的默认语义一致）。
                for (int index = 0; index < txnIds.size(); index++) {
                    long accountId = preview.importableRows().get(index).accountId();
                    FamilySecurityRepository.ResourceAccess accountAccess = securityRepository
                            .access(SecuredResourceType.ACCOUNT, accountId)
                            .orElseThrow(AccessDeniedException::new);
                    DataVisibility visibility = accountAccess.visibility() == DataVisibility.FAMILY
                            ? DataVisibility.FAMILY : DataVisibility.PRIVATE;
                    accessControl.assign(actor, SecuredResourceType.TXN, txnIds.get(index),
                            actor.memberId(), visibility);
                }
                batches.update(batch.succeeded(preview.validCount(), preview.warningRowCount(),
                        snapshot.getFileName().toString(), now())
                        .withId(id));
                audit.success(actor, AuditAction.IMPORT, AuditLog.TargetType.TXN, null,
                        Map.of("file", preview.fileName(),
                                "sha256", preview.fileSha256() == null ? "" : preview.fileSha256()),
                        Map.of("batchId", id, "imported", preview.validCount(),
                                "warnings", preview.warningRowCount(),
                                "dateRange", minDate + " ~ " + maxDate,
                                "snapshot", snapshot.getFileName().toString()));
                return id;
            });
            log.info("导入完成：批次 {}，{} 笔账单（快照 {}）", batchId, preview.validCount(),
                    snapshot.getFileName());
            return new ImportResult(batchId, preview.validCount(), preview.warningRowCount(),
                    snapshot, previous.map(ImportBatch::createdAt).orElse(null));
        } catch (RuntimeException failure) {
            recordFailure(actor, batch, preview, failure);
            throw failure;
        }
    }

    /**
     * 记录失败批次。
     *
     * <p>另起一个事务：主事务已经回滚了，这条 {@code RUNNING} 记录必须被改成 {@code FAILED}
     * 才能如实反映"这次导入没有成功"。写这条记录本身再失败也不能掩盖原始错误——
     * 原始异常照旧抛给调用方。
     */
    private void recordFailure(AccessContext actor, ImportBatch batch, ImportPreview preview, RuntimeException failure) {
        try {
            long batchId = transactions.inTransaction(() -> {
                long id = batches.insert(batch);
                batches.update(batch.failed(preview.errorRowCount() + 1,
                        String.format("导入失败，已全部回滚：%s", failure.getMessage()),
                        now()).withId(id));
                return id;
            });
            audit.failure(actor, AuditAction.IMPORT, AuditLog.TargetType.IMPORT_BATCH, batchId, null,
                    String.format("导入失败（批次 %d，批次记录已保留）：%s", batchId,
                            failure.getMessage()));
            log.warn("导入失败（批次 {} 已记录为失败，数据未写入）：{}", batchId, failure.getMessage());
        } catch (RuntimeException recordFailure) {
            log.error("记录导入失败批次时又出错了（原始失败：{}）", failure.getMessage(), recordFailure);
        }
    }

    // =====================================================================
    // 第三步：整批撤销（BR-911/912）
    // =====================================================================

    /** 导入成功的结果。 */
    public record ImportResult(long batchId, int importedRows, int warningRows,
                               java.nio.file.Path snapshot, LocalDateTime previousImportAt) {

        /** 同一份文件之前导入过时，提醒用户（重复导入是很常见的手误）。 */
        public boolean isRepeatOfEarlierImport() {
            return previousImportAt != null;
        }

        public String describe() {
            String base = String.format("已导入 %d 笔账单", importedRows);
            if (warningRows > 0) {
                base += String.format("（%d 行有警告）", warningRows);
            }
            base += String.format("，可在「数据导入」页撤销本次导入；快照：%s", snapshot.getFileName());
            return base;
        }
    }

    /** 整批撤销的结果。 */
    public record RevertResult(int voided, int skipped, Path snapshot) {

        public String describe() {
            if (skipped == 0) {
                return String.format("已撤销该批次 %d 笔账单（已生成快照 %s）", voided, snapshot.getFileName());
            }
            return String.format("已撤销 %d 笔，跳过 %d 笔（之前已作废）", voided, skipped);
        }
    }

    /**
     * 整批撤销：把这批账单全部作废（不是删除），余额随之回退。
     *
     * <p>幂等（BR-912）：已经撤销过的批次会直接拒绝，而不是"再撤销一次"——
     * 后者会让用户在不知情的情况下把余额多退一遍。
     */
    public RevertResult undoBatch(AccessContext actor, long batchId, String reason) {
        ImportBatch batch = requireBatch(batchId);
        if (batch.status() == ImportBatchStatus.REVERTED) {
            throw new BusinessException(
                    String.format("这个批次已经撤销过了（%s）。", Formatters.toDisplay(batch.revertedAt())),
                    "无需再次撤销，账单没有被重复回退。");
        }
        if (!batch.canRevert()) {
            throw new BusinessException(
                    String.format("这个批次的状态是「%s」，不能撤销。", batch.status().label()),
                    "只有成功导入且未撤销过的批次可以撤销。");
        }
        String trimmed = reason == null || reason.isBlank() ? "整批撤销导入" : reason.strip();
        Path snapshot = snapshots.beforeOperation("IMPORT_REVERT");
        List<Long> txnIds = txns.findIdsByImportBatch(batchId);
        // 撤销导入的"作废账单"与"把批次标记为已撤销"必须在**同一个事务**里：
        // 拆成两个事务时，进程在两段之间中断会留下"账单已经作废、批次却还写着成功导入"的
        // 不一致状态——用户再点一次撤销才可能发现，而那时已经很难判断发生了什么。
        // 事务管理器支持嵌套，voidBatch 内部的事务会并入这里的外层事务。
        TransactionService.BatchVoidResult voided = transactions.inTransaction(() -> {
            TransactionService.BatchVoidResult result =
                    transactionService.voidBatch(actor, txnIds, "撤销导入（" + trimmed + "）", snapshot);
            batches.update(batch.reverted(trimmed, now()));
            audit.success(actor, AuditAction.IMPORT_UNDO, AuditLog.TargetType.TXN, null,
                    Map.of("batchId", batchId, "status", batch.status().dbValue()),
                    Map.of("status", ImportBatchStatus.REVERTED.dbValue(), "voided", result.voided(),
                            "reason", trimmed, "snapshot", snapshot.getFileName().toString()));
            return result;
        });
        log.info("已撤销导入批次 {}：作废 {} 笔、跳过 {} 笔", batchId, voided.voided(), voided.skipped());
        return new RevertResult(voided.voided(), voided.skipped(), snapshot);
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).withNano(0);
    }

    // =====================================================================
    // 查询
    // =====================================================================

    public ImportBatch requireBatch(long batchId) {
        return batches.findById(batchId)
                .orElseThrow(() -> new BusinessException("找不到这个导入批次。", "请刷新列表后重试。"));
    }

    public List<ImportBatch> listBatches() {
        return batches.findAll();
    }

    /** 某批次关联的账单笔数（撤销前的核对）。 */
    public long txnCountOfBatch(long batchId) {
        return batches.countTxns(batchId);
    }

    // =====================================================================
    // 导入档案（BR-913）
    // =====================================================================

    /** 把映射保存为档案（同名则更新，避免用户为了改一个默认账户被迫换个名称）。 */
    public long saveProfile(String name, SourceFormat format, ColumnMapping mapping) {
        String trimmed = name == null ? "" : name.strip();
        if (trimmed.isEmpty()) {
            throw new BusinessException("请给这个导入档案起个名字。", "例如「招商银行流水」。");
        }
        if (trimmed.length() > ImportProfile.MAX_NAME_LENGTH) {
            throw new BusinessException(String.format("档案名称最多 %d 个字。",
                    ImportProfile.MAX_NAME_LENGTH));
        }
        mapping.requireComplete();
        String mappingJson = Json.toAuditJson(mapping);
        Optional<ImportProfile> existing = profiles.findByName(trimmed);
        return transactions.inTransaction(() -> {
            if (existing.isPresent()) {
                profiles.update(existing.get().withMapping(mappingJson, null));
        log.info("已更新导入档案 {}", existing.orElseThrow().id());
                return existing.get().id();
            }
            long id = profiles.insert(ImportProfile.create(trimmed, format, mappingJson, null));
        log.info("已保存导入档案 {}", id);
            return id;
        });
    }

    /** 读取档案里的映射；内容损坏时给出可读的提示而不是一串 JSON 错误。 */
    public ColumnMapping mappingOf(ImportProfile profile) {
        try {
            ColumnMapping mapping = Json.fromJson(profile.mappingJson(), ColumnMapping.class);
            if (mapping == null) {
                throw new IllegalStateException("空内容");
            }
            return mapping;
        } catch (RuntimeException e) {
            throw new BusinessException(
                    String.format("导入档案「%s」的内容已经损坏，无法使用。", profile.name()),
                    "请重新配置一次列映射并覆盖保存这个档案。");
        }
    }

    public List<ImportProfile> listProfiles() {
        return profiles.findAll();
    }

    public List<ImportProfile> listProfiles(SourceFormat format) {
        return profiles.findByFormat(format);
    }

    public void deleteProfile(long profileId) {
        transactions.inTransaction(() -> {
            profiles.deleteById(profileId);
            return null;
        });
    }

    // =====================================================================
    // 内部小工具
    // =====================================================================

    /**
     * 只解析当前身份可见的账户。
     *
     * <p>这里刻意不调用无 actor 的 {@code AccountRepository.findAll()}：导入预览同样属于
     * 家庭财务读取，必须与报表/列表使用同一资源边界。返回列表包含可见的停用账户，
     * 以便给出“已停用、回退默认账户”的警告；名称索引再过滤为可记账账户。
     */
    private Map<Long, Account> indexAccounts(AccessContext actor) {
        Map<Long, Account> map = new LinkedHashMap<>();
        familyFinance.accounts(actor, false)
                .forEach(account -> map.put(account.id(), account));
        return map;
    }

    private static Map<String, Account> indexAccountsByName(java.util.Collection<Account> values) {
        Map<String, Account> map = new LinkedHashMap<>();
        // 与分类/成员一致：只收"可用于新记账"的账户。
        // 少了这个过滤，导入会把新账单写进用户已经停用的账户（G-25）。
        values.stream()
                .filter(Account::isSelectable)
                .forEach(account -> map.put(account.name().toLowerCase(Locale.ROOT), account));
        return map;
    }

    private Map<Long, Category> indexCategories() {
        Map<Long, Category> map = new LinkedHashMap<>();
        categories.findAll().forEach(category -> map.put(category.id(), category));
        return map;
    }

    private static Map<String, Category> indexCategoriesByName(java.util.Collection<Category> values) {
        Map<Long, Category> byId = new LinkedHashMap<>();
        values.forEach(category -> byId.put(category.id(), category));
        Map<String, Category> map = new LinkedHashMap<>();
        // 只收"可用于新记账"的分类（父分类停用时子分类也不可选，见 Category.isSelectable）。
        // 否则导入会绕开"停用后不能再用于新记账"这条规则（G-25）。
        for (Category category : values.stream().filter(Category::isSelectable).toList()) {
            map.put(category.name().toLowerCase(Locale.ROOT), category);
            if (category.parentId() != null) {
                Category parent = byId.get(category.parentId());
                if (parent != null) {
                    String path = parent.name() + " / " + category.name();
                    map.put(path.toLowerCase(Locale.ROOT), category);
                }
            }
        }
        return map;
    }

    private Map<Long, Member> indexMembers() {
        Map<Long, Member> map = new LinkedHashMap<>();
        members.findAll().forEach(member -> map.put(member.id(), member));
        return map;
    }

    private static Map<String, Member> indexMembersByName(java.util.Collection<Member> values) {
        Map<String, Member> map = new LinkedHashMap<>();
        // 同上：停用的成员不该被导入解析到
        values.stream()
                .filter(Member::isSelectable)
                .forEach(member -> map.put(member.name().toLowerCase(Locale.ROOT), member));
        return map;
    }

    /** 文件内容指纹：用于"这个文件是不是导过了"（同一份文件重复导入是很常见的手误）。 */
    private static String sha256Of(Path file) {
        try (java.io.InputStream input = Files.newInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) > 0) {
                digest.update(buffer, 0, read);
            }
            StringBuilder hex = new StringBuilder();
            for (byte value : digest.digest()) {
                hex.append(String.format("%02x", value));
            }
            return hex.toString();
        } catch (Exception e) {
            // 指纹只用于提示，算不出来不影响导入
            log.debug("计算文件指纹失败：{}", e.toString());
            return null;
        }
    }
}
