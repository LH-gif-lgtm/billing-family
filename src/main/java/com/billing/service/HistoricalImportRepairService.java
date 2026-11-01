package com.billing.service;

import com.billing.db.TxManager;
import com.billing.domain.AuditAction;
import com.billing.domain.AuditLog;
import com.billing.domain.DataVisibility;
import com.billing.domain.ImportBatch;
import com.billing.domain.ImportBatchStatus;
import com.billing.domain.Member;
import com.billing.domain.PageResult;
import com.billing.domain.SecuredResourceType;
import com.billing.domain.Txn;
import com.billing.infra.BusinessException;
import com.billing.infra.Json;
import com.billing.repository.FamilySecurityRepository;
import com.billing.repository.ImportBatchRepository;
import com.billing.repository.MemberRepository;
import com.billing.repository.TxnRepository;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 历史导入授权修复。
 *
 * <h2>为什么需要它</h2>
 * P5-0 之前导入的账单可能只有 {@code txn.import_batch_id}，没有对应的
 * {@code resource_access(TXN, id)}。这些账单仍然存在于数据库、余额也正确，但授权查询
 * （列表、报表、导出、智能分析）看不到它们。直接批量“补成管理员”会制造新的越权，
 * 因此本工具只在证据足够时修复，其余情况明确拒绝。
 *
 * <h2>确定性规则（缺一不可）</h2>
 * <ol>
 *   <li>批次状态为 {@code SUCCESS}；失败/已撤销批次不自动补；</li>
 *   <li>该批次存在且仅存在一条成功的 {@code IMPORT} 审计；</li>
 *   <li>审计 operator 是 {@code identity:N}，身份与成员仍然存在；</li>
 *   <li>账户本身有授权；</li>
 *   <li>账户为家庭可见，或账户所有者正是该历史操作者。否则“操作者能导入这笔”
 *       只能靠当时的隐私授权解释，而历史授权没有留痕，拒绝猜测。</li>
 * </ol>
 * 满足以上条件时，owner 取历史导入操作者；可见性按 P5-0 同一规则：
 * 家庭账户 → FAMILY，其余 → PRIVATE。整个过程不读取当前登录身份。
 *
 * <p>本类不写 SQL；读取复用既有仓储，写入复用 {@link FamilySecurityRepository#saveAccess}。
 */
public final class HistoricalImportRepairService {

    /** 自动修复要求人工输入的确认词。 */
    public static final String CONFIRM_WORD = "REPAIR_IMPORT_ACCESS";

    private static final int AUDIT_PAGE_SIZE = 500;
    private static final int DIAGNOSIS_LIMIT = 100_000;
    private static final Pattern OPERATOR_IDENTITY = Pattern.compile("identity:(\\d+)");

    private final ImportBatchRepository batches;
    private final TxnRepository txns;
    private final FamilySecurityRepository security;
    private final MemberRepository members;
    private final AuditService audit;
    private final TxManager transactions;
    private final SafetySnapshotService snapshots;
    private final Clock clock;

    public HistoricalImportRepairService(ImportBatchRepository batches, TxnRepository txns,
            FamilySecurityRepository security, MemberRepository members, AuditService audit,
            TxManager transactions, SafetySnapshotService snapshots, Clock clock) {
        this.batches = batches;
        this.txns = txns;
        this.security = security;
        this.members = members;
        this.audit = audit;
        this.transactions = transactions;
        this.snapshots = snapshots;
        this.clock = clock;
    }

    /** 只读诊断；不创建快照、不写审计、不修改任何数据。 */
    public Diagnosis diagnose() {
        List<AuditEvidence> audits = loadImportAudits();
        Map<Long, List<AuditEvidence>> auditsByBatch = new HashMap<>();
        for (AuditEvidence evidence : audits) {
            if (evidence.batchId() != null) {
                auditsByBatch.computeIfAbsent(evidence.batchId(), ignored -> new ArrayList<>())
                        .add(evidence);
            }
        }

        int totalImportTxns = 0;
        List<Row> rows = new ArrayList<>();
        int scanned = 0;
        for (ImportBatch batch : batches.findAll()) {
            List<Txn> batchTxns = txns.findByImportBatch(batch.id());
            totalImportTxns += batchTxns.size();
            for (Txn txn : batchTxns) {
                if (scanned >= DIAGNOSIS_LIMIT) {
                    break;
                }
                scanned++;
                if (security.access(SecuredResourceType.TXN, txn.id()).isPresent()) {
                    continue;
                }
                rows.add(classify(batch, txn, auditsByBatch.getOrDefault(batch.id(), List.of())));
            }
            if (scanned >= DIAGNOSIS_LIMIT) {
                break;
            }
        }

        long repairable = rows.stream().filter(Row::repairable).count();
        long ambiguous = rows.size() - repairable;
        return new Diagnosis(totalImportTxns, rows.size(), (int) repairable, (int) ambiguous,
                rows.size() >= DIAGNOSIS_LIMIT, List.copyOf(rows));
    }

    /**
     * 受控修复：先诊断，再生成本地快照，最后在一个事务里只补缺失的授权并写审计。
     *
     * <p>确认词不对、没有可修复项时都不会生成快照或写库。重复执行是幂等的：
     * 第二次会看到没有缺项并直接返回。
     */
    public RepairResult repair(String confirmation) {
        if (!CONFIRM_WORD.equals(confirmation)) {
            throw new BusinessException("确认词不正确，历史导入授权没有被修改。",
                    "请先运行诊断，确认结果后再输入确认词。");
        }
        Diagnosis before = diagnose();
        List<Row> repairable = before.rows().stream().filter(Row::repairable).toList();
        if (repairable.isEmpty()) {
            return new RepairResult(0, 0, before, null,
                    before.ambiguous() > 0
                            ? "没有可自动修复项；仍有无法判断的记录，需要人工处理。"
                            : "没有发现缺少授权的导入交易。");
        }

        Path snapshot = snapshots.beforeOperation("IMPORT_REPAIR");
        LocalDateTime now = LocalDateTime.now(clock).withNano(0);
        RepairCounts counts = transactions.inTransaction(() -> {
            // 在写事务内重新诊断：如果诊断与写入之间数据发生变化，以事务内事实为准。
            Diagnosis inside = diagnose();
            int inserted = 0;
            int alreadyPresent = 0;
            for (Row row : inside.rows()) {
                if (!row.repairable()) {
                    continue;
                }
                if (security.access(SecuredResourceType.TXN, row.txnId()).isPresent()) {
                    alreadyPresent++;
                    continue;
                }
                security.saveAccess(SecuredResourceType.TXN, row.txnId(), row.householdId(),
                        row.ownerMemberId(), row.visibility(), now);
                inserted++;
            }
            audit.success(null, AuditAction.IMPORT_REPAIR, AuditLog.TargetType.TXN, null,
                    Map.of("missing", before.missingAccess(),
                            "repairable", before.repairable(),
                            "ambiguous", before.ambiguous()),
                    Map.of("repaired", inserted,
                            "alreadyPresent", alreadyPresent,
                            "ambiguousRemaining", inside.ambiguous(),
                            "snapshot", snapshot.getFileName().toString()));
            return new RepairCounts(inserted, alreadyPresent);
        });

        Diagnosis after = diagnose();
        String message = counts.inserted() == 0
                ? "没有需要补写的授权；重复执行不会产生重复记录。"
                : String.format("已为 %d 笔历史导入账单补写授权。", counts.inserted());
        return new RepairResult(counts.inserted(), counts.alreadyPresent(), after, snapshot,
                message);
    }

    private Row classify(ImportBatch batch, Txn txn, List<AuditEvidence> batchAudits) {
        if (batch.status() != ImportBatchStatus.SUCCESS) {
            return Row.ambiguous(batch, txn, "批次状态为 " + batch.status().label()
                    + "，不自动补授权");
        }
        FamilySecurityRepository.ResourceAccess accountAccess = security
                .access(SecuredResourceType.ACCOUNT, txn.accountId()).orElse(null);
        if (accountAccess == null) {
            return Row.ambiguous(batch, txn, "账户本身没有授权，无法确定可见性");
        }

        List<AuditEvidence> valid = batchAudits.stream()
                .filter(evidence -> evidence.operatorIdentityId() != null)
                .toList();
        if (valid.isEmpty()) {
            return Row.ambiguous(batch, txn, "没有可关联的成功导入审计，无法确定历史操作者");
        }
        if (valid.size() > 1) {
            return Row.ambiguous(batch, txn, "同一批次有多条成功导入审计，操作者不唯一");
        }
        AuditEvidence evidence = valid.getFirst();
        Optional<com.billing.domain.UserIdentity> identity =
                security.findIdentity(evidence.operatorIdentityId());
        if (identity.isEmpty()) {
            return Row.ambiguous(batch, txn, "历史导入身份已不存在");
        }
        Optional<Member> member = members.findById(identity.orElseThrow().memberId());
        if (member.isEmpty()) {
            return Row.ambiguous(batch, txn, "历史导入身份对应的成员已不存在");
        }

        long ownerMemberId = identity.orElseThrow().memberId();
        DataVisibility visibility;
        if (accountAccess.visibility() == DataVisibility.FAMILY) {
            visibility = DataVisibility.FAMILY;
        } else if (accountAccess.ownerMemberId() == ownerMemberId) {
            visibility = DataVisibility.PRIVATE;
        } else {
            return Row.ambiguous(batch, txn,
                    "账户不是家庭可见，且历史操作者不是账户所有者；当时的隐私授权无留痕，拒绝推断");
        }
        return Row.repairable(batch, txn, accountAccess.householdId(), ownerMemberId, visibility,
                "历史导入审计 identity:" + evidence.operatorIdentityId()
                        + "，账户授权无冲突");
    }

    private List<AuditEvidence> loadImportAudits() {
        List<AuditEvidence> result = new ArrayList<>();
        int page = 1;
        while (true) {
            PageResult<AuditLog> chunk = audit.query(null, null, AuditAction.IMPORT,
                    null, null, page, AUDIT_PAGE_SIZE);
            for (AuditLog entry : chunk.items()) {
                if (entry.result() != AuditLog.AuditResult.SUCCESS) {
                    continue;
                }
                Long batchId = batchIdOf(entry.afterJson());
                Long identityId = operatorIdentityOf(entry.operator());
                result.add(new AuditEvidence(entry.id(), batchId, identityId));
            }
            if (!chunk.hasNext()) {
                return result;
            }
            page++;
        }
    }

    private static Long batchIdOf(String afterJson) {
        if (afterJson == null || afterJson.isBlank()) {
            return null;
        }
        try {
            Map<?, ?> map = Json.fromJson(afterJson, Map.class);
            if (map == null) {
                return null;
            }
            Object value = map.get("batchId");
            if (value instanceof Number number) {
                return number.longValue();
            }
            if (value instanceof String text) {
                return Long.parseLong(text);
            }
            return null;
        } catch (RuntimeException malformed) {
            // 截断/摘要审计无法安全关联批次；按“不唯一/无证据”处理，而不是猜测。
            return null;
        }
    }

    private static Long operatorIdentityOf(String operator) {
        if (operator == null) {
            return null;
        }
        Matcher matcher = OPERATOR_IDENTITY.matcher(operator);
        return matcher.matches() ? Long.parseLong(matcher.group(1)) : null;
    }

    public record Diagnosis(int totalImportTxns, int missingAccess, int repairable, int ambiguous,
                            boolean truncated, List<Row> rows) {

        public String describe() {
            return String.format("导入交易 %d 笔；缺少授权 %d 笔；可自动修复 %d 笔；"
                            + "无法判断 %d 笔%s",
                    totalImportTxns, missingAccess, repairable, ambiguous,
                    truncated ? "（诊断达到上限，结果已截断）" : "");
        }
    }

    public record Row(long txnId, long batchId, String fileName, String txnTime,
                      long amountMinor, String txnStatus,
                      boolean repairable, long householdId, Long ownerMemberId,
                      DataVisibility visibility, String reason) {

        static Row repairable(ImportBatch batch, Txn txn, long householdId, long ownerMemberId,
                DataVisibility visibility, String reason) {
            return new Row(txn.id(), batch.id(), batch.fileName(), txn.txnTime().toString(),
                    txn.amountMinor().toMinor(), txn.status().dbValue(), true, householdId,
                    ownerMemberId, visibility, reason);
        }

        static Row ambiguous(ImportBatch batch, Txn txn, String reason) {
            return new Row(txn.id(), batch.id(), batch.fileName(), txn.txnTime().toString(),
                    txn.amountMinor().toMinor(), txn.status().dbValue(), false, 0, null,
                    null, reason);
        }
    }

    public record RepairResult(int repaired, int alreadyPresent, Diagnosis remaining,
                               Path snapshot, String message) {

        public int ambiguousRemaining() {
            return remaining.ambiguous();
        }
    }

    private record AuditEvidence(long auditId, Long batchId, Long operatorIdentityId) {
    }

    private record RepairCounts(int inserted, int alreadyPresent) {
    }
}
