package com.billing.integration.finance;

import com.billing.integration.finance.ApprovedFinancePolicy.DualAgingResult;
import com.billing.integration.finance.ApprovedFinancePolicy.ReceivableActivity;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * D-11=B 双口径应收账龄的隔离业务服务。
 *
 * <p>通过端口读取合成/隔离的未结应收活动，不直接访问正式数据库；不自动核销、
 * 不自动坏账、不修改历史。正式数据接入仍需 Gate 0 与授权适配器。
 */
public final class ReceivableAgingService {

    /** 只读端口：返回截至日仍可能未结的应收活动（含部分收款/核销/贷项/退款）。 */
    public interface Port {
        List<ReceivableActivity> openActivities(LocalDate cutoff);
    }

    private final Port port;

    public ReceivableAgingService(Port port) {
        this.port = Objects.requireNonNull(port, "port");
    }

    public DualAgingResult generate(LocalDate cutoff) {
        if (cutoff == null) throw new IllegalArgumentException("账龄截止日不能为空。");
        List<ReceivableActivity> activities = port.openActivities(cutoff);
        if (activities == null) throw new IllegalStateException("应收端口返回 null，拒绝生成账龄。");
        return ApprovedFinancePolicy.receivableAgingDualFromActivity(activities, cutoff);
    }

    public String preview(LocalDate cutoff) {
        return ApprovedFinancePolicy.renderDualAgingPreview(generate(cutoff));
    }

    public String exportCsv(LocalDate cutoff) {
        return ApprovedFinancePolicy.renderDualAgingCsv(generate(cutoff));
    }
}
