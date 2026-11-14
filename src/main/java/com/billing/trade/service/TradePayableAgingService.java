package com.billing.trade.service;

import com.billing.infra.BusinessException;
import com.billing.trade.repository.TradePayableRepository;
import com.billing.trade.security.TradeAuthorizationService;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * D-11=B 到期逾期口径（应付对称，正式模块实现）。
 *
 * <p>口径与 p5-modern {@code ApprovedFinancePolicy.receivableAgingDual} 的
 * 到期逾期半边完全一致，由共享金向量测试对账：
 * <ul>
 *   <li>逾期 = 截止日 − 到期日；到期日当天及以后不算逾期；</li>
 *   <li>桶为 未到期 / 逾期 1-30 / 31-60 / 61-90 / 90 天以上 / 无到期日；</li>
 *   <li>缺到期日单列「无到期日」，绝不推断；不自动坏账核销；</li>
 *   <li>VOID 与零余额应付不参与；截止日必须展示。</li>
 * </ul>
 *
 * <p>应付余额不是成本敏感数据，读路径仅 RECEIVABLE_PAYABLE BROWSE 授权。
 */
public final class TradePayableAgingService {

    private static final List<String> OVERDUE_LABELS = List.of("未到期", "逾期 1-30 天",
            "逾期 31-60 天", "逾期 61-90 天", "逾期 90 天以上", "无到期日");

    private final TradePayableRepository payables;
    private final TradeAuthorizationService authorization;

    public TradePayableAgingService(TradePayableRepository payables,
                                    TradeAuthorizationService authorization) {
        this.payables = Objects.requireNonNull(payables);
        this.authorization = Objects.requireNonNull(authorization);
    }

    /** 应付到期逾期报表；截止日必填，记账日晚于截止日直接拒绝。 */
    public PayableAgingReport overdueAging(long operatorId, LocalDate cutoff) {
        Objects.requireNonNull(cutoff, "账龄截止日不能为空");
        authorization.require(operatorId, TradeModule.RECEIVABLE_PAYABLE,
                TradeOperation.BROWSE);
        List<TradePayableRepository.AgingSourceRow> rows = payables.agingSourceRows();
        Map<String, long[]> overdue = buckets(OVERDUE_LABELS);
        long total = 0;
        int open = 0;
        int missingDueDate = 0;
        for (TradePayableRepository.AgingSourceRow row : rows) {
            if (row.documentDate().isAfter(cutoff)) {
                throw new BusinessException("应付 " + row.id() + " 的记账日期晚于截止日，拒绝出账。");
            }
            long remaining = row.balanceMinor();
            if (remaining <= 0) {
                continue;
            }
            total += remaining;
            open++;
            if (row.dueDate() == null) {
                missingDueDate++;
                add(overdue, "无到期日", remaining);
            } else if (!row.dueDate().isBefore(cutoff)) {
                add(overdue, "未到期", remaining);
            } else {
                long overdueDays = ChronoUnit.DAYS.between(row.dueDate(), cutoff);
                add(overdue, overdueLabel(overdueDays), remaining);
            }
        }
        return new PayableAgingReport(cutoff, total, open,
                toRows(overdue, OVERDUE_LABELS), missingDueDate);
    }

    private static Map<String, long[]> buckets(List<String> labels) {
        Map<String, long[]> map = new LinkedHashMap<>();
        for (String label : labels) {
            map.put(label, new long[2]);
        }
        return map;
    }

    private static String overdueLabel(long days) {
        if (days <= 30) return "逾期 1-30 天";
        if (days <= 60) return "逾期 31-60 天";
        if (days <= 90) return "逾期 61-90 天";
        return "逾期 90 天以上";
    }

    private static void add(Map<String, long[]> buckets, String label, long amountMinor) {
        long[] cell = buckets.get(label);
        if (cell == null) {
            throw new BusinessException("未定义的账龄桶：" + label);
        }
        cell[0] += amountMinor;
        cell[1]++;
    }

    private static List<AgingRow> toRows(Map<String, long[]> buckets, List<String> labels) {
        List<AgingRow> rows = new ArrayList<>();
        for (String label : labels) {
            long[] cell = buckets.get(label);
            rows.add(new AgingRow(label, cell[0], (int) cell[1]));
        }
        return rows;
    }

    /** 单口径账龄行（label, 金额分, 笔数）。 */
    public record AgingRow(String label, long amountMinor, int count) {
    }

    /** 应付到期逾期报表（金额为分）。 */
    public record PayableAgingReport(LocalDate cutoff, long totalRemainingMinor, int openItems,
                                     List<AgingRow> rows, int missingDueDate) {
        public PayableAgingReport {
            rows = List.copyOf(rows);
        }
    }
}
