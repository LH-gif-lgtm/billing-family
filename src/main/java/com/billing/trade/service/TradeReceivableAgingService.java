package com.billing.trade.service;

import com.billing.infra.BusinessException;
import com.billing.trade.repository.TradeSettlementRepository;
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
 * D-11=B 双口径应收账龄（正式模块实现）。
 *
 * <p>口径与 p5-modern {@code ApprovedFinancePolicy.receivableAgingDual} 完全一致：
 * <ul>
 *   <li>开票账龄：账龄 = 截止日 − 开票日（源单据日期），自然日，不调节假日；
 *       桶为 0-30 / 31-60 / 61-90 / 90 天以上；</li>
 *   <li>到期逾期：逾期 = 截止日 − 到期日；到期日当天及以后不算逾期；
 *       桶为 未到期 / 逾期 1-30 / 31-60 / 61-90 / 90 天以上；</li>
 *   <li>缺到期日单列「无到期日」，绝不推断；不自动坏账核销；</li>
 *   <li>VOID 与零余额应收不参与；截止日必须展示。</li>
 * </ul>
 *
 * <p>一致性由 p5-modern 集成模块的一致性测试用同一合成账套对账证明：
 * 正式服务输出与已批政策实现逐桶相等。读路径仅 BROWSE 授权，不写任何数据。
 */
public final class TradeReceivableAgingService {

    private static final List<String> INVOICE_LABELS =
            List.of("0-30 天", "31-60 天", "61-90 天", "90 天以上");
    private static final List<String> OVERDUE_LABELS = List.of("未到期", "逾期 1-30 天",
            "逾期 31-60 天", "逾期 61-90 天", "逾期 90 天以上", "无到期日");

    private final TradeSettlementRepository settlements;
    private final TradeAuthorizationService authorization;

    public TradeReceivableAgingService(TradeSettlementRepository settlements,
                                       TradeAuthorizationService authorization) {
        this.settlements = Objects.requireNonNull(settlements);
        this.authorization = Objects.requireNonNull(authorization);
    }

    /** 双口径账龄报表；截止日必填，开票日晚于截止日直接拒绝。 */
    public DualAgingReport dualAging(long operatorId, LocalDate cutoff) {
        Objects.requireNonNull(cutoff, "账龄截止日不能为空");
        authorization.require(operatorId, TradeModule.RECEIVABLE_PAYABLE,
                TradeOperation.BROWSE);
        List<TradeSettlementRepository.AgingSourceRow> rows = settlements.agingSourceRows();
        Map<String, long[]> invoice = buckets(INVOICE_LABELS);
        Map<String, long[]> overdue = buckets(OVERDUE_LABELS);
        long total = 0;
        int open = 0;
        int missingDueDate = 0;
        for (TradeSettlementRepository.AgingSourceRow row : rows) {
            if (row.documentDate().isAfter(cutoff)) {
                throw new BusinessException("应收 " + row.id() + " 的开票日期晚于截止日，拒绝出账。");
            }
            long remaining = row.balanceMinor();
            if (remaining <= 0) {
                continue;
            }
            long invoiceDays = ChronoUnit.DAYS.between(row.documentDate(), cutoff);
            add(invoice, invoiceLabel(invoiceDays), remaining);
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
        AgingReport invoiceAging = new AgingReport("开票账龄", cutoff, total, open,
                toRows(invoice, INVOICE_LABELS), missingDueDate);
        AgingReport overdueAging = new AgingReport("到期逾期", cutoff, total, open,
                toRows(overdue, OVERDUE_LABELS), missingDueDate);
        return new DualAgingReport(cutoff, invoiceAging, overdueAging, total);
    }

    private static Map<String, long[]> buckets(List<String> labels) {
        Map<String, long[]> map = new LinkedHashMap<>();
        for (String label : labels) {
            map.put(label, new long[2]);
        }
        return map;
    }

    private static String invoiceLabel(long days) {
        if (days <= 30) return "0-30 天";
        if (days <= 60) return "31-60 天";
        if (days <= 90) return "61-90 天";
        return "90 天以上";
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

    /** 单口径账龄报表；双口径共享同一未结集合，total/open 一致。 */
    public record AgingReport(String basis, LocalDate cutoff, long totalRemainingMinor,
                              int openItems, List<AgingRow> rows, int missingDueDate) {
        public AgingReport {
            rows = List.copyOf(rows);
        }
    }

    /** 双口径账龄报表：开票账龄 + 到期逾期同出。 */
    public record DualAgingReport(LocalDate cutoff, AgingReport invoiceAging,
                                  AgingReport overdueAging, long totalRemainingMinor) {
    }

    /**
     * 双口径账龄 CSV（UTF-8 BOM，`口径,桶,金额,笔数`）。
     * 格式与 p5-modern {@code ApprovedFinancePolicy.renderDualAgingCsv} 一致，
     * 同一场景下两模块输出逐字节可比（金额以元两位小数呈现）。
     */
    public String exportCsv(long operatorId, LocalDate cutoff) {
        DualAgingReport report = dualAging(operatorId, cutoff);
        StringBuilder csv = new StringBuilder("\uFEFF口径,桶,金额,笔数\n");
        appendCsvRows(csv, "开票账龄", report.invoiceAging());
        appendCsvRows(csv, "到期逾期", report.overdueAging());
        return csv.toString();
    }

    private static void appendCsvRows(StringBuilder csv, String basis, AgingReport aging) {
        for (AgingRow row : aging.rows()) {
            csv.append(csvCell(basis)).append(',')
                    .append(csvCell(row.label())).append(',')
                    .append(yuan(row.amountMinor())).append(',')
                    .append(row.count()).append('\n');
        }
    }

    private static String yuan(long amountMinor) {
        boolean negative = amountMinor < 0;
        long abs = Math.abs(amountMinor);
        String text = abs / 100 + "." + (abs % 100 < 10 ? "0" : "") + abs % 100;
        return negative ? "-" + text : text;
    }

    private static String csvCell(String value) {
        String text = value == null ? "" : value;
        if (!text.isEmpty() && "=+-@\t\r".indexOf(text.charAt(0)) >= 0) {
            text = "'" + text;
        }
        return '"' + text.replace("\"", "\"\"") + '"';
    }
}
