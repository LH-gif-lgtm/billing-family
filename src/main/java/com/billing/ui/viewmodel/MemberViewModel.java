package com.billing.ui.viewmodel;

import com.billing.domain.Member;
import com.billing.service.MemberService;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

/**
 * 家庭成员页视图模型（P-12）。
 *
 * <p>默认成员的规则在这里变成界面可执行的判断：默认成员不能停用（BR-605），
 * 因此界面会禁用它的"停用"按钮并说明原因，而不是让用户点了才被拒绝。
 */
public final class MemberViewModel {

    /** 成员行。 */
    public record MemberRow(long id, String name, String statusLabel, boolean active, boolean isDefault,
                            String remark, long transactionCount) {

        /** 停用按钮是否可用（默认成员不可停用）。 */
        public boolean canDeactivate() {
            return active && !isDefault;
        }

        public String badges() {
            return isDefault ? "默认成员" : "";
        }
    }

    private final MemberService memberService;

    private final ObservableList<MemberRow> members = FXCollections.observableArrayList();
    private final ReadOnlyStringWrapper summaryText = new ReadOnlyStringWrapper("");

    public MemberViewModel(MemberService memberService) {
        this.memberService = memberService;
    }

    public ObservableList<MemberRow> members() {
        return members;
    }

    public ReadOnlyStringProperty summaryTextProperty() {
        return summaryText.getReadOnlyProperty();
    }

    public void reload() {
        members.setAll(memberService.list().stream().map(this::toRow).toList());
        String defaultName = memberService.defaultMember().map(Member::name).orElse("未设置");
        summaryText.set(String.format("共 %d 位成员，默认成员：%s", members.size(), defaultName));
    }

    /** 新建成员；返回提示。 */
    public String create(String name, String remark) {
        memberService.create(name, remark);
        reload();
        return "已新增成员「" + name.strip() + "」";
    }

    /** 改名与备注；返回提示。 */
    public String rename(long memberId, String newName, String remark) {
        memberService.update(memberId, newName, remark);
        reload();
        return "已保存成员「" + newName.strip() + "」";
    }

    /** 停用成员（默认成员会被 Service 拒绝并给出出路）。 */
    public String deactivate(long memberId) {
        Member member = memberService.require(memberId);
        memberService.deactivate(memberId);
        reload();
        return "已停用成员「" + member.name() + "」，历史账单仍然保留";
    }

    /** 重新启用成员。 */
    public String activate(long memberId) {
        Member member = memberService.require(memberId);
        memberService.activate(memberId);
        reload();
        return "已启用成员「" + member.name() + "」";
    }

    /** 切换默认成员；返回提示。 */
    public String setDefault(long memberId) {
        Member member = memberService.require(memberId);
        memberService.switchDefault(memberId);
        reload();
        return "默认成员已改为「" + member.name() + "」";
    }

    private MemberRow toRow(Member member) {
        return new MemberRow(member.id(), member.name(), member.status().label(), member.isActive(),
                member.isDefault(), member.remark(), memberService.referenceCount(member.id()));
    }
}
