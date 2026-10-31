package com.billing.service;

import com.billing.db.DbException;
import com.billing.db.IntegrityChecker;
import com.billing.db.TxManager;
import com.billing.domain.Account;
import com.billing.domain.AccountType;
import com.billing.domain.ActiveStatus;
import com.billing.domain.AuditAction;
import com.billing.domain.AuditLog;
import com.billing.domain.BalanceBreakdown;
import com.billing.domain.Money;
import com.billing.infra.BusinessException;
import com.billing.repository.AccountRepository;
import com.billing.repository.TxnRepository;
import com.billing.security.AccessContext;
import com.billing.service.validation.ValidationResult;
import com.billing.service.validation.Validators;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 账户业务：创建/修改/停用/删除空账户、余额构成、余额校验与重算。
 *
 * <p><b>本类不含"余额调整"</b>：余额调整的本质是"生成一笔账单"（走 {@code LedgerEffects} 推导余额），
 * 因此它属于阶段 7 的交易路径，而不是账户模块。这里只提供
 * {@link #adjustmentDelta}（差额计算）与 {@link #breakdown}（余额构成）供那条路径使用。
 *
 * <p>规则与数据库约束的分工：本层负责给出<b>可行动的中文提示</b>（"该账户已被 128 笔账单使用，
 * 无法删除，可以改为停用"），数据库的触发器与 CHECK 负责"即使有人绕过本层也拦得住"（G-20/G-23）。
 * 两者都在，才叫三层保护。
 */
public final class AccountService {

    private static final Logger log = LoggerFactory.getLogger(AccountService.class);

    private final AccountRepository accounts;
    private final TxnRepository txns;
    private final TxManager transactions;
    private final AuditService audit;
    private final IntegrityChecker integrity;
    private final SafetySnapshotService snapshots;

    public AccountService(AccountRepository accounts, TxnRepository txns, TxManager transactions,
                          AuditService audit, IntegrityChecker integrity,
                          SafetySnapshotService snapshots) {
        this.accounts = accounts;
        this.txns = txns;
        this.transactions = transactions;
        this.audit = audit;
        this.integrity = integrity;
        this.snapshots = snapshots;
    }

    /** 新建账户的命令。 */
    public record CreateCommand(String name, AccountType type, Money initialBalance, String remark) {
    }

    /** 修改账户的命令（不含初始余额与当前余额：两者各有专用入口）。 */
    public record UpdateCommand(long id, String name, AccountType type, int sortOrder, String remark) {
    }

    // =====================================================================
    // 增删改
    // =====================================================================

    /** 新建账户，返回其 id。 */
    public long create(AccessContext actor, CreateCommand command) {
        ValidationResult validation = new ValidationResult();
        Validators.name(validation, command.name(), "账户名称");
        Validators.remark(validation, command.remark());
        if (command.type() == null) {
            validation.reject("type", "请选择账户类型");
        }
        if (command.initialBalance() == null) {
            validation.reject("initialBalance", "请填写初始余额（没有余额就填 0）");
        } else {
            // 初始余额有它自己的上限（与 DB 的 initial_balance_minor CHECK 一致）。
            // 原来用的是"余额上限"，比数据库宽两个数量级 → 中间那段值界面放行、写库才被拒。
            command.initialBalance().requireWithinInitialBalanceLimit();
        }
        validation.throwIfInvalid();

        String name = command.name().strip();
        if (accounts.existsByName(name)) {
            throw new BusinessException(String.format("已存在一个叫「%s」的启用账户。", name),
                    "请换一个名称，或先把旧账户停用。");
        }
        Money initial = command.initialBalance();
        return transactions.inTransaction(() -> {
            long id = accounts.insert(Account.create(name, command.type(), initial));
            audit.success(actor, AuditAction.ACCOUNT_CREATE, AuditLog.TargetType.ACCOUNT, id,
                    Map.of("name", name, "type", command.type().dbValue(),
                            "initialBalanceMinor", initial.toMinor()));
            return id;
        });
    }

    /** 修改账户基本信息。 */
    public void update(AccessContext actor, UpdateCommand command) {
        Account existing = require(command.id());
        ValidationResult validation = new ValidationResult();
        Validators.name(validation, command.name(), "账户名称");
        Validators.remark(validation, command.remark());
        if (command.type() == null) {
            validation.reject("type", "请选择账户类型");
        }
        validation.throwIfInvalid();

        String name = command.name().strip();
        if (!name.equals(existing.name()) && accounts.existsByName(name)) {
            throw new BusinessException(String.format("已存在一个叫「%s」的启用账户。", name),
                    "请换一个名称；若那是同一个账户的不同叫法，跳过这次修改即可。");
        }
        Account updated = new Account(existing.id(), name, command.type(),
                existing.initialBalanceMinor(), existing.balanceMinor(), existing.status(),
                command.sortOrder(), command.remark(), existing.createdAt(), existing.updatedAt());
        transactions.inTransaction(() -> {
            accounts.update(updated);
            audit.success(actor, AuditAction.ACCOUNT_UPDATE, AuditLog.TargetType.ACCOUNT, existing.id(),
                    Map.of("name", existing.name(), "type", existing.type().dbValue(),
                            "sortOrder", existing.sortOrder()),
                    Map.of("name", updated.name(), "type", updated.type().dbValue(),
                            "sortOrder", updated.sortOrder()));
            return null;
        });
    }

    /**
     * 停用账户（G-23）。
     *
     * <p>停用不影响历史：账单、统计与账户详情都保留，只是不能再用于新记账。
     */
    public void deactivate(AccessContext actor, long accountId) {
        Account existing = require(accountId);
        if (!existing.isActive()) {
            throw new BusinessException("该账户已经是停用状态。");
        }
        if (accounts.countActive() <= 1) {
            throw new BusinessException("至少要保留一个启用中的账户，否则无法记账。",
                    "请先新建或启用另一个账户，再停用这个。");
        }
        transactions.inTransaction(() -> {
            accounts.update(existing.withStatus(ActiveStatus.INACTIVE));
            audit.success(actor, AuditAction.ACCOUNT_DEACTIVATE, AuditLog.TargetType.ACCOUNT, accountId,
                    Map.of("name", existing.name(), "status", ActiveStatus.ACTIVE.dbValue()),
                    Map.of("name", existing.name(), "status", ActiveStatus.INACTIVE.dbValue()));
            return null;
        });
    }

    /** 重新启用账户（名称冲突时给出明确提示）。 */
    public void activate(AccessContext actor, long accountId) {
        Account existing = require(accountId);
        if (existing.isActive()) {
            throw new BusinessException("该账户已经是启用状态。");
        }
        if (accounts.existsByName(existing.name())) {
            throw new BusinessException(String.format("已有另一个启用账户叫「%s」，无法同时启用两个同名账户。",
                    existing.name()), "请先给其中一个改名。");
        }
        transactions.inTransaction(() -> {
            accounts.update(existing.withStatus(ActiveStatus.ACTIVE));
            audit.success(actor, AuditAction.ACCOUNT_ACTIVATE, AuditLog.TargetType.ACCOUNT, accountId,
                    Map.of("name", existing.name(), "status", ActiveStatus.INACTIVE.dbValue()),
                    Map.of("name", existing.name(), "status", ActiveStatus.ACTIVE.dbValue()));
            return null;
        });
    }

    /**
     * 删除"从未使用过"的账户（BR-408）。
     *
     * <p>三个条件必须同时满足：没有任何账单引用、初始余额为 0、当前余额为 0。
     * 只要有一项不满足，就只能停用——因为删除会让某个历史数字失去解释。
     */
    public void deleteIfEmpty(AccessContext actor, long accountId) {
        Account existing = require(accountId);
        long references = txns.countByAccount(accountId);
        if (references > 0) {
            throw new BusinessException(String.format("该账户已被 %d 笔账单使用，不能删除。", references),
                    "可以改为停用：历史记录会完整保留，只是不再用于新记账。");
        }
        if (!existing.initialBalanceMinor().isZero() || !existing.balanceMinor().isZero()) {
            throw new BusinessException("该账户的余额不为 0，删除会丢失金额信息，因此不能删除。",
                    "请先处理余额（转账或余额调整），或改为停用。");
        }
        transactions.inTransaction(() -> {
            accounts.deleteById(accountId);
            audit.success(actor, AuditAction.ACCOUNT_DELETE, AuditLog.TargetType.ACCOUNT, accountId,
                    Map.of("name", existing.name(), "type", existing.type().dbValue()));
            return null;
        });
    }

    // =====================================================================
    // 查询与核对
    // =====================================================================

    /** 取账户；不存在时给出明确提示（而不是空指针）。 */
    public Account require(long accountId) {
        return accounts.findById(accountId)
                .orElseThrow(() -> new BusinessException("找不到该账户，可能已被删除。", "请刷新列表后重试。"));
    }

    public List<Account> list() {
        return accounts.findAll();
    }

    /** 记账可选的账户（启用中的）。 */
    public List<Account> listActive() {
        return accounts.findActive();
    }

    /** 启用账户的总资产。 */
    public Money totalAssets() {
        return accounts.totalActiveBalance();
    }

    /**
     * 余额构成分解（BR-412）：六项之和等于余额，用户可自行核对。
     */
    public BalanceBreakdown breakdown(long accountId) {
        Account account = require(accountId);
        TxnRepository.BalanceBreakdownRaw raw = txns.balanceBreakdown(accountId,
                account.initialBalanceMinor().toMinor(), account.balanceMinor().toMinor());
        return new BalanceBreakdown(raw.initialMinor(), raw.incomeMinor(), raw.expenseMinor(),
                raw.transferInMinor(), raw.transferOutMinor(), raw.adjustmentMinor(),
                raw.cachedBalanceMinor());
    }

    /**
     * 余额调整所需的差额（实际余额 − 系统余额）。
     *
     * <p>返回差额而不是"新余额"，是因为余额必须由流水推导：调用方拿到差额后，
     * 通过阶段 7 的 {@code TransactionService.createAdjustment} 生成一笔「余额调整」账单。
     */
    public Money adjustmentDelta(long accountId, Money actualBalance) {
        Account account = require(accountId);
        return account.adjustmentDelta(actualBalance);
    }

    /** 数据体检中的余额一致性部分（INV-1 的自动验证）。 */
    public List<IntegrityChecker.BalanceDiscrepancy> verifyBalances() {
        return integrity.findBalanceDiscrepancies();
    }

    /**
     * 以流水重算全部不一致账户的余额（G-18 的修复动作）。
     *
     * <p>三条安全约束缺一不可：
     * <ol>
     *   <li><b>事前预快照</b>——修复前先留退路，快照失败则中止；</li>
     *   <li><b>只改缓存列</b>——不生成账单、不改写历史（账单没错，是缓存错了）；</li>
     *   <li><b>逐账户写审计</b>——记录修复前后的值，事后可追溯。</li>
     * </ol>
     *
     * @return 实际修复的账户数（0 表示本来就一致）
     */
    public int recalculateBalances() {
        List<IntegrityChecker.BalanceDiscrepancy> discrepancies = integrity.findBalanceDiscrepancies();
        if (discrepancies.isEmpty()) {
            return 0;
        }
        Path snapshot = snapshots.beforeOperation("RECALC");
        log.warn("开始以流水重算余额：{} 个账户不一致，已生成快照 {}", discrepancies.size(), snapshot);

        transactions.inTransaction(() -> {
            for (IntegrityChecker.BalanceDiscrepancy discrepancy : discrepancies) {
                Money computed = Money.ofMinor(discrepancy.computedMinor());
                accounts.overwriteBalance(discrepancy.accountId(), computed);
                audit.success(AuditAction.BALANCE_RECALC, AuditLog.TargetType.ACCOUNT,
                        discrepancy.accountId(),
                        Map.of("cachedBalanceMinor", discrepancy.cachedMinor()),
                        Map.of("computedBalanceMinor", discrepancy.computedMinor(),
                                "snapshot", snapshot.getFileName().toString()));
            }
            return null;
        });
        return discrepancies.size();
    }

    /** 账户是否存在（供界面做前置判断）。 */
    public boolean exists(long accountId) {
        return accounts.findById(accountId).isPresent();
    }
}
