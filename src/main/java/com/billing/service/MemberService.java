package com.billing.service;

import com.billing.db.TxManager;
import com.billing.domain.ActiveStatus;
import com.billing.domain.AuditAction;
import com.billing.domain.AuditLog;
import com.billing.domain.Member;
import com.billing.infra.BusinessException;
import com.billing.repository.MemberRepository;
import com.billing.repository.TxnRepository;
import com.billing.service.validation.ValidationResult;
import com.billing.service.validation.Validators;
import java.util.List;
import java.util.Map;

/**
 * 家庭成员业务。
 *
 * <p>规则要点（BR-602~605）：全局有且仅有一个默认成员；<b>默认成员不能被停用或删除</b>，
 * 必须先指定新的默认成员。理由很实际：新记账表单依赖默认成员来减少点击，
 * 若默认成员被停用，每次记账都要额外选一次成员。
 */
public final class MemberService {

    private final MemberRepository members;
    private final TxnRepository txns;
    private final TxManager transactions;
    private final AuditService audit;

    public MemberService(MemberRepository members, TxnRepository txns, TxManager transactions,
                         AuditService audit) {
        this.members = members;
        this.txns = txns;
        this.transactions = transactions;
        this.audit = audit;
    }

    /** 新建成员，返回其 id。 */
    public long create(String name, String remark) {
        ValidationResult validation = new ValidationResult();
        Validators.name(validation, name, "成员名称");
        Validators.remark(validation, remark);
        validation.throwIfInvalid();

        String trimmed = name.strip();
        if (members.existsByName(trimmed)) {
            throw new BusinessException(String.format("已经有叫「%s」的成员了。", trimmed), "请换一个名称。");
        }
        return transactions.inTransaction(() -> {
            long id = members.insert(Member.create(trimmed));
            if (remark != null && !remark.isBlank()) {
                members.update(new Member(id, trimmed, ActiveStatus.ACTIVE, false, 0, remark.strip(),
                        null, null));
            }
            audit.success(AuditAction.MEMBER_CREATE, AuditLog.TargetType.MEMBER, id,
                    Map.of("name", trimmed));
            return id;
        });
    }

    /** 修改成员名称与备注。 */
    public void update(long memberId, String newName, String remark) {
        Member existing = require(memberId);
        ValidationResult validation = new ValidationResult();
        Validators.name(validation, newName, "成员名称");
        Validators.remark(validation, remark);
        validation.throwIfInvalid();

        String trimmed = newName.strip();
        if (!trimmed.equals(existing.name()) && members.existsByName(trimmed)) {
            throw new BusinessException(String.format("已经有叫「%s」的成员了。", trimmed), "请换一个名称。");
        }
        Member updated = new Member(existing.id(), trimmed, existing.status(), existing.isDefault(),
                existing.sortOrder(), remark, existing.createdAt(), existing.updatedAt());
        transactions.inTransaction(() -> {
            members.update(updated);
            audit.success(AuditAction.MEMBER_UPDATE, AuditLog.TargetType.MEMBER, memberId,
                    Map.of("name", existing.name()), Map.of("name", trimmed));
            return null;
        });
    }

    /**
     * 停用成员（BR-605：默认成员不可停用）。
     *
     * <p>停用只影响"能否被新账单选择"，历史账单与成员统计不受影响。
     */
    public void deactivate(long memberId) {
        Member existing = require(memberId);
        if (!existing.isActive()) {
            throw new BusinessException("该成员已经是停用状态。");
        }
        if (!existing.canBeDeactivated()) {
            throw new BusinessException(String.format("「%s」是默认成员，不能停用。", existing.name()),
                    "请先把默认成员切换到其他人，再停用这个成员。");
        }
        transactions.inTransaction(() -> {
            members.update(existing.withStatus(ActiveStatus.INACTIVE));
            audit.success(AuditAction.MEMBER_DEACTIVATE, AuditLog.TargetType.MEMBER, memberId,
                    Map.of("name", existing.name(), "status", "ACTIVE"),
                    Map.of("name", existing.name(), "status", "INACTIVE"));
            return null;
        });
    }

    /** 重新启用成员。 */
    public void activate(long memberId) {
        Member existing = require(memberId);
        if (existing.isActive()) {
            throw new BusinessException("该成员已经是启用状态。");
        }
        transactions.inTransaction(() -> {
            members.update(existing.withStatus(ActiveStatus.ACTIVE));
            audit.success(AuditAction.MEMBER_UPDATE, AuditLog.TargetType.MEMBER, memberId,
                    Map.of("name", existing.name(), "status", "INACTIVE"),
                    Map.of("name", existing.name(), "status", "ACTIVE"));
            return null;
        });
    }

    /**
     * 切换默认成员（BR-602）。
     *
     * <p>目标成员必须启用——默认成员是"记账表单默认选中的那个人"，
     * 指向一个停用成员等于没有默认值。
     */
    public void switchDefault(long memberId) {
        Member target = require(memberId);
        if (!target.isActive()) {
            throw new BusinessException(String.format("「%s」处于停用状态，不能设为默认成员。", target.name()),
                    "请先启用该成员。");
        }
        Member previous = members.findDefault().orElse(null);
        if (previous != null && previous.id().equals(target.id())) {
            throw new BusinessException(String.format("「%s」已经是默认成员了。", target.name()));
        }
        transactions.inTransaction(() -> {
            members.switchDefault(memberId);
            audit.success(AuditAction.MEMBER_DEFAULT_CHANGE, AuditLog.TargetType.MEMBER, memberId,
                    Map.of("previousDefault", previous == null ? "" : previous.name()),
                    Map.of("default", target.name()));
            return null;
        });
    }

    public List<Member> list() {
        return members.findAll();
    }

    /** 记账可选的成员（启用中的）。 */
    public List<Member> listActive() {
        return members.findActive();
    }

    /** 默认成员（记账表单预选用）。 */
    public java.util.Optional<Member> defaultMember() {
        return members.findDefault();
    }

    public Member require(long memberId) {
        return members.findById(memberId)
                .orElseThrow(() -> new BusinessException("找不到该成员，可能已被删除。", "请刷新列表后重试。"));
    }

    /** 某成员被多少笔账单引用（用于界面提示"该成员有 128 笔账单"）。 */
    public long referenceCount(long memberId) {
        return txns.countByMember(memberId);
    }
}
