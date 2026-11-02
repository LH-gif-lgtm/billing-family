package com.billing.service;

import com.billing.db.ConnectionManager;
import com.billing.db.TxManager;
import com.billing.domain.AuditAction;
import com.billing.domain.DataVisibility;
import com.billing.domain.SecuredResourceType;
import com.billing.infra.BusinessException;
import com.billing.repository.LegacyAccessScanRepository;
import com.billing.repository.MemberRepository;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 旧版（Phase 4）资源授权缺口的只读诊断与受控修复。
 *
 * <h2>为什么不能自动修复</h2>
 * Phase 4 的 {@code account}/{@code budget}/{@code recurring_rule} 没有 owner 列，
 * {@code txn.member_id} 也允许为空。缺 {@code resource_access} 时，数据库里没有任何
 * 字段能证明这些资源属于谁。把管理员或"默认成员"当成所有者只是猜测，会制造越权。
 * 因此本工具默认只诊断；真正的写入必须由操作者显式给出 owner、可见性与确认词。
 *
 * <h2>三类缺口</h2>
 * <ul>
 *   <li>{@link Kind#HISTORICAL_IMPORT_ORPHAN}：有导入批次证据，交给
 *       {@link HistoricalImportRepairService}；本工具不处理。</li>
 *   <li>{@link Kind#DETERMINISTIC}：行内已有 owner 证据（txn.member_id /
 *       recurring_rule.member_id），可确定归属。</li>
 *   <li>{@link Kind#NEEDS_CONFIRMATION} / {@link Kind#UNKNOWN_OWNER}：没有 owner 证据。
 *       单成员家庭可给出建议值，但仍需用户确认；多成员家庭保持 UNKNOWN_OWNER。</li>
 * </ul>
 *
 * <p>写入路径：先快照，再在单事务内逐行 {@code INSERT OR IGNORE}，最后重新扫描验证。
 * 已有授权永远不会被覆盖，因此重复执行为 0 行，天然幂等。
 */
public final class LegacyAccessRepairService {

    /** 写入必须人工输入的确认词。 */
    public static final String CONFIRM_WORD = "REPAIR_LEGACY_ACCESS";

    /** 缺口分类。 */
    public enum Kind {
        DETERMINISTIC,
        NEEDS_CONFIRMATION,
        UNKNOWN_OWNER,
        HISTORICAL_IMPORT_ORPHAN
    }

    /** 一行缺口证据。 */
    public record Row(Kind kind, SecuredResourceType type, long id, String label,
                      Long suggestedOwnerMemberId, String reason) {
    }

    /** 只读诊断结果。 */
    public record Diagnosis(int missingAccounts, int missingTxns, int missingBudgets,
                            int missingRecurringRules, int deterministic, int needsConfirmation,
                            int unknownOwner, int historicalImportOrphans, List<Row> rows) {

        public int totalMissing() {
            return missingAccounts + missingTxns + missingBudgets + missingRecurringRules;
        }

        public String describe() {
            return String.format(
                    "缺失授权 %d 项（账户 %d / 账单 %d / 预算 %d / 固定账单 %d）；"
                            + "可确定归属 %d，需用户确认 %d，UNKNOWN_OWNER %d，历史导入 %d（另用 import-repair）",
                    totalMissing(), missingAccounts, missingTxns, missingBudgets,
                    missingRecurringRules, deterministic, needsConfirmation, unknownOwner,
                    historicalImportOrphans);
        }
    }

    /** 修复结果。 */
    public record RepairResult(Path snapshot, int inserted, int skippedHistoricalImport,
                               int skippedOwnerConflict, int skippedUnknownOwner,
                               Diagnosis remaining, String message) {
    }

    private final ConnectionManager connections;
    private final TxManager transactions;
    private final MemberRepository members;
    private final AuditService audit;
    private final SafetySnapshotService snapshots;
    private final Clock clock;
    private final LegacyAccessScanRepository repository;

    public LegacyAccessRepairService(ConnectionManager connections, TxManager transactions,
            MemberRepository members, AuditService audit, SafetySnapshotService snapshots,
            Clock clock) {
        this(connections, transactions, members, audit, snapshots, clock,
                new LegacyAccessScanRepository(connections));
    }

    /** 测试可注入仓储；生产构造器始终使用真实 SQL 仓储。 */
    LegacyAccessRepairService(ConnectionManager connections, TxManager transactions,
            MemberRepository members, AuditService audit, SafetySnapshotService snapshots,
            Clock clock, LegacyAccessScanRepository repository) {
        this.connections = connections;
        this.transactions = transactions;
        this.members = members;
        this.audit = audit;
        this.snapshots = snapshots;
        this.clock = clock;
        this.repository = repository;
    }

    /** 只读诊断；不写快照、不写审计、不改数据。 */
    public Diagnosis diagnose() {
        var memberIds = members.findAll().stream().map(member -> member.id()).toList();
        Long onlyMember = memberIds.size() == 1 ? memberIds.get(0) : null;
        List<Row> rows = new ArrayList<>();
        for (var resource : repository.missingAccounts()) {
            rows.add(missingWithoutOwner(resource.type(), resource.id(), resource.label(),
                    onlyMember));
        }
        for (var resource : repository.missingTxns()) {
            rows.add(classifyTxn(resource.id(), resource.label(), resource.memberId(),
                    resource.imported(), onlyMember));
        }
        for (var resource : repository.missingBudgets()) {
            rows.add(missingWithoutOwner(resource.type(), resource.id(), resource.label(),
                    onlyMember));
        }
        for (var resource : repository.missingRecurringRules()) {
            rows.add(classifyRecurring(resource.id(), resource.label(), resource.memberId(),
                    onlyMember));
        }
        return summarize(rows);
    }

    private static Row missingWithoutOwner(SecuredResourceType type, long id, String label,
            Long onlyMember) {
        Kind kind = onlyMember == null ? Kind.UNKNOWN_OWNER : Kind.NEEDS_CONFIRMATION;
        String reason = onlyMember == null
                ? "表内没有 owner 字段，无法确定归属"
                : "表内没有 owner 字段；当前家庭只有一个成员，建议值需人工确认";
        return new Row(kind, type, id, label, onlyMember, reason);
    }

    private static Row classifyTxn(long id, String label, Long owner, boolean imported,
            Long onlyMember) {
        if (imported) {
            return new Row(Kind.HISTORICAL_IMPORT_ORPHAN, SecuredResourceType.TXN,
                    id, label, owner,
                    "存在导入批次，应由 import-repair 依据批次/审计证据处理");
        }
        if (owner != null) {
            return new Row(Kind.DETERMINISTIC, SecuredResourceType.TXN, id, label,
                    owner, "账单记录本身带有 member_id");
        }
        Kind kind = onlyMember == null ? Kind.UNKNOWN_OWNER : Kind.NEEDS_CONFIRMATION;
        return new Row(kind, SecuredResourceType.TXN, id, label, onlyMember,
                onlyMember == null
                        ? "账单没有 member_id，无法确定归属"
                        : "账单没有 member_id；单成员家庭建议值需人工确认");
    }

    private static Row classifyRecurring(long id, String label, Long owner, Long onlyMember) {
        if (owner != null) {
            return new Row(Kind.DETERMINISTIC, SecuredResourceType.RECURRING_RULE,
                    id, label, owner, "固定账单记录本身带有 member_id");
        }
        Kind kind = onlyMember == null ? Kind.UNKNOWN_OWNER : Kind.NEEDS_CONFIRMATION;
        return new Row(kind, SecuredResourceType.RECURRING_RULE, id, label, onlyMember,
                onlyMember == null
                        ? "固定账单没有 member_id，无法确定归属"
                        : "固定账单没有 member_id；单成员家庭建议值需人工确认");
    }

    private static Diagnosis summarize(List<Row> rows) {
        int accounts = 0;
        int txns = 0;
        int budgets = 0;
        int recurring = 0;
        int deterministic = 0;
        int needsConfirmation = 0;
        int unknown = 0;
        int imported = 0;
        for (Row row : rows) {
            switch (row.type()) {
                case ACCOUNT -> accounts++;
                case TXN -> txns++;
                case BUDGET -> budgets++;
                case RECURRING_RULE -> recurring++;
                default -> { }
            }
            switch (row.kind()) {
                case DETERMINISTIC -> deterministic++;
                case NEEDS_CONFIRMATION -> needsConfirmation++;
                case UNKNOWN_OWNER -> unknown++;
                case HISTORICAL_IMPORT_ORPHAN -> imported++;
            }
        }
        return new Diagnosis(accounts, txns, budgets, recurring, deterministic,
                needsConfirmation, unknown, imported, List.copyOf(rows));
    }

    /**
     * 受控修复。
     *
     * @param ownerMemberId 缺口的归属成员；必须显式给出
     * @param visibility    写入的可见性
     * @param confirmation  必须精确等于 {@link #CONFIRM_WORD}
     */
    public RepairResult repair(long ownerMemberId, DataVisibility visibility,
            String confirmation) {
        if (!CONFIRM_WORD.equals(confirmation)) {
            throw new BusinessException("确认词不正确，旧版授权修复未执行。",
                    "数据没有被修改。请重新阅读修复预览后再操作。");
        }
        if (members.findById(ownerMemberId).isEmpty()) {
            throw new BusinessException("指定的成员不存在，旧版授权修复未执行。",
                    "数据没有被修改。请使用现有成员 ID。");
        }
        Diagnosis before = diagnose();
        int skippedUnknown = before.unknownOwner();
        List<Row> candidates = before.rows().stream()
                .filter(row -> row.kind() == Kind.DETERMINISTIC
                        || row.kind() == Kind.NEEDS_CONFIRMATION)
                .toList();
        if (candidates.isEmpty()) {
            return new RepairResult(null, 0, before.historicalImportOrphans(), 0,
                    skippedUnknown, before,
                    "没有可安全修复的旧版授权缺口；UNKNOWN_OWNER 保持隔离，未写入任何授权。");
        }
        Path snapshot = snapshots.beforeOperation("LEGACY_ACCESS_REPAIR");
        int[] inserted = {0};
        int[] ownerConflicts = {0};
        try {
            transactions.inTransaction(() -> {
                LocalDateTime now = LocalDateTime.now(clock);
                for (Row row : candidates) {
                    if (row.kind() == Kind.DETERMINISTIC
                            && row.suggestedOwnerMemberId() != null
                            && row.suggestedOwnerMemberId() != ownerMemberId) {
                        ownerConflicts[0]++;
                        continue;
                    }
                    inserted[0] += insertIfMissing(row.type(), row.id(), ownerMemberId,
                            visibility, now);
                }
                if (inserted[0] > 0) {
                    Map<String, Object> detail = new LinkedHashMap<>();
                    detail.put("ownerMemberId", ownerMemberId);
                    detail.put("visibility", visibility.name());
                    detail.put("inserted", inserted[0]);
                    detail.put("ownerConflicts", ownerConflicts[0]);
                    audit.success(AuditAction.LEGACY_ACCESS_REPAIR, "resource_access", null,
                            detail);
                }
                return null;
            });
        } catch (RuntimeException failure) {
            throw new BusinessException("旧版授权修复失败，事务已回滚。",
                    "数据没有被修改。修复前快照：" + snapshot + "；原因：" + failure.getMessage());
        }
        Diagnosis remaining = diagnose();
        return new RepairResult(snapshot, inserted[0], remaining.historicalImportOrphans(),
                ownerConflicts[0], skippedUnknown, remaining,
                String.format("已补写 %d 项授权；跳过历史导入 %d 项、UNKNOWN_OWNER %d 项、归属冲突 %d 项；%s",
                        inserted[0], remaining.historicalImportOrphans(), skippedUnknown,
                        ownerConflicts[0], remaining.describe()));
    }

    private int insertIfMissing(SecuredResourceType type, long resourceId, long ownerMemberId,
            DataVisibility visibility, LocalDateTime now) {
        return repository.insertIfMissing(type, resourceId, ownerMemberId, visibility, now);
    }
}
