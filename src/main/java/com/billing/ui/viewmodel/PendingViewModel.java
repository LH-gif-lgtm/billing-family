package com.billing.ui.viewmodel;

import com.billing.domain.Money;
import com.billing.domain.RecurringOccurrence;
import com.billing.infra.BusinessException;
import com.billing.infra.Formatters;
import com.billing.service.RecurringService;
import com.billing.service.TransactionCommand;
import com.billing.service.FamilyFinanceService;
import com.billing.security.SecuritySession;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

/**
 * 待确认账单页视图模型（P-17）。
 *
 * <p>这一页是整个固定账单功能里<b>唯一会动钱的地方</b>：确认之前，草稿只是一条提醒；
 * 确认之后才生成账单、才改余额。因此：
 * <ul>
 *   <li>进入页面时先尝试生成到期草稿（可以随便刷新，幂等），再列出待确认项；</li>
 *   <li>每条都可以「修改后入账」——金额与日期可改，因为水电费每月都不一样（BR-805）；</li>
 *   <li>「跳过」必须填原因（BR-806）；</li>
 *   <li>过期清理只由用户点击触发，不在生成流程里自动执行（自动过期等于悄悄丢掉提醒）。</li>
 * </ul>
 */
public final class PendingViewModel {

    /** 待确认行。 */
    public record PendingRow(
            long id,
            String ruleName,
            String dueDateText,
            String amountText,
            String accountName,
            String categoryPath,
            String memberName,
            long overdueDays,
            boolean overdue,
            String skipHint) {

        /** 逾期提示（未逾期时为空串，界面据此决定是否标红）。 */
        public String overdueText() {
            return overdue ? String.format("逾期 %d 天", overdueDays) : "";
        }
    }

    private final RecurringService recurringService;
    private final FamilyFinanceService familyFinance;
    private final SecuritySession session;

    private final ObservableList<PendingRow> rows = FXCollections.observableArrayList();
    private final ReadOnlyStringWrapper summaryText = new ReadOnlyStringWrapper("");
    private final ReadOnlyStringWrapper generateNoticeText = new ReadOnlyStringWrapper("");

    public PendingViewModel(RecurringService recurringService) {
        this.recurringService = recurringService;
        this.familyFinance = null;
        this.session = null;
    }

    public PendingViewModel(RecurringService recurringService, FamilyFinanceService familyFinance,
            SecuritySession session) {
        this.recurringService = recurringService;
        this.familyFinance = familyFinance;
        this.session = session;
    }

    public ObservableList<PendingRow> rows() {
        return rows;
    }

    public ReadOnlyStringProperty summaryTextProperty() {
        return summaryText.getReadOnlyProperty();
    }

    /** 本次刷新生成的草稿提示（没有新草稿时为空串）。 */
    public ReadOnlyStringProperty generateNoticeTextProperty() {
        return generateNoticeText.getReadOnlyProperty();
    }

    /**
     * 刷新：列出当前身份有权查看的待确认项。
     *
     * <p>有写权限的身份（管理员 / 普通成员）先按当前日期生成到期草稿（幂等），再列出；
     * 访客等只读身份<b>只列出</b>已有的待确认项——生成草稿是需要写权限的操作，
     * 页面刷新不应触发它，也不应因权限拒绝而中断整页刷新（PERM-MAN-01）。
     */
    public void reload() {
        LocalDate today = LocalDate.now();
        List<RecurringService.PendingRow> pending;
        if (familyFinance == null) {
            RecurringService.GenerationResult result = recurringService.generateDue(null, today);
            generateNoticeText.set(result.hasNewDrafts() || !result.notices().isEmpty()
                    ? result.describe() : "");
            pending = recurringService.listPending();
        } else {
            var actor = session.requireCurrent();
            if (actor.role().canWrite()) {
                familyFinance.generateDueRecurring(actor, today);
                generateNoticeText.set("");
            } else {
                // 只读身份：不触发草稿生成；提示行如实说明，避免被误读为"已生成 0 条"
                generateNoticeText.set("访客身份只查看待确认账单；生成到期草稿需要可写权限。");
            }
            pending = familyFinance.pendingRecurringRows(actor);
        }
        rows.setAll(pending.stream()
                .map(row -> toRow(row, today))
                .toList());
        if (rows.isEmpty()) {
            summaryText.set("当前没有待确认账单");
        } else {
            long overdue = rows.stream().filter(PendingRow::overdue).count();
            summaryText.set(overdue == 0
                    ? String.format("共 %d 笔待确认，确认后才会记账", rows.size())
                    : String.format("共 %d 笔待确认，其中 %d 笔已逾期", rows.size(), overdue));
        }
    }

    /** 确认入账；金额与日期可以改（BR-805）。 */
    public String confirm(long occurrenceId, Money amount, LocalDate txnDate, String remark) {
        RecurringService.PendingRow row = requireRow(occurrenceId);
        LocalDateTime when = txnDate == null
                ? row.occurrence().dueDate().atTime(defaultHour(), 0)
                : txnDate.atTime(defaultHour(), 0);
        // 确认时用户已经看过这笔草稿，因此带上 confirmed=true：不再重复弹"疑似重复"（BR-805）
        TransactionCommand command = new TransactionCommand(row.rule().txnType(), amount,
                row.rule().accountId(), null, row.rule().categoryId(), row.rule().memberId(), when,
                remark == null || remark.isBlank() ? row.rule().name() : remark.strip(), null, true);
        long txnId = familyFinance == null ? recurringService.confirm(null, occurrenceId, command)
                : familyFinance.confirmRecurring(session.requireCurrent(), occurrenceId, command);
        reload();
        return String.format("已按 %s 入账（%s），账单编号 %d，可在「账单」里查看",
                amount.format(), row.rule().name(), txnId);
    }

    /** 跳过本次（原因必填）。 */
    public String skip(long occurrenceId, String reason) {
        RecurringService.PendingRow row = requireRow(occurrenceId);
        if (familyFinance == null) recurringService.skip(null, occurrenceId, reason);
        else familyFinance.skipRecurring(session.requireCurrent(), occurrenceId, reason);
        reload();
        return String.format("已跳过 %s（%s）", row.occurrence().dueDate(), reason.strip());
    }

    /** 清理过期草稿。 */
    public String expireOld(int days) {
        int expired = familyFinance == null ? recurringService.expireOldDrafts(null, days)
                : familyFinance.expireRecurring(session.requireCurrent(), days);
        reload();
        return expired == 0
                ? String.format("没有超过 %d 天仍未处理的待确认账单", days)
                : String.format("已把 %d 条超过 %d 天未处理的账单标记为已过期（不会入账，也不再提醒）",
                        expired, days);
    }

    /** 确认入账时的默认时间（用当前小时，避免把一批账单全记在 00:00）。 */
    public int defaultHour() {
        return Formatters.now().getHour();
    }

    /** 按到期日推断的建议入账日期（就是到期日当天）。 */
    public LocalDate suggestedDate(long occurrenceId) {
        return requireRow(occurrenceId).occurrence().dueDate();
    }

    public Money suggestedAmount(long occurrenceId) {
        return requireRow(occurrenceId).occurrence().amount();
    }

    /** 待确认行的展示信息（对话框标题等）。 */
    public String describe(long occurrenceId) {
        RecurringService.PendingRow row = requireRow(occurrenceId);
        return String.format("%s · %s · %s", row.occurrence().dueDate(), row.rule().name(),
                row.occurrence().amount().format());
    }

    private RecurringService.PendingRow requireRow(long occurrenceId) {
        List<RecurringService.PendingRow> pending = familyFinance == null
                ? recurringService.listPending()
                : familyFinance.pendingRecurringRows(session.requireCurrent());
        return pending.stream()
                .filter(row -> row.occurrence().id() == occurrenceId)
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        "这条待确认账单已经处理过了。", "请刷新列表查看最新状态。"));
    }

    private static PendingRow toRow(RecurringService.PendingRow row, LocalDate today) {
        RecurringOccurrence occurrence = row.occurrence();
        return new PendingRow(occurrence.id(), row.rule().name(),
                occurrence.dueDate().toString(), occurrence.amount().format(),
                row.accountName(), row.categoryPath(),
                row.memberName() == null ? "" : row.memberName(),
                occurrence.overdueDays(today), occurrence.isOverdue(today),
                occurrence.dueDate() + " 的「" + row.rule().name() + "」");
    }
}
