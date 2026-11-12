package com.billing.integration.bridge;

import static com.billing.integration.contract.Contracts.*;

import com.billing.integration.contract.Contracts;
import com.billing.integration.synthetic.SyntheticAdapters;

/**
 * R14-04 正式读端口收口：默认未配置时五个端口全部失败关闭；
 * 仅显式合成模式可访问，且不得回退正式服务或数据库。
 */
public final class FormalReadPorts {
    private final Mode mode;
    private final SyntheticAdapters adapters;

    private FormalReadPorts(Mode mode, SyntheticAdapters adapters) {
        this.mode = mode;
        this.adapters = adapters;
    }

    public enum Mode { UNCONFIGURED, SYNTHETIC_ISOLATED }

    public static FormalReadPorts unconfigured() { return new FormalReadPorts(Mode.UNCONFIGURED, null); }

    public static FormalReadPorts synthetic(SyntheticAdapters adapters) {
        if (adapters == null) throw new AccessDeniedException(ErrorCode.NOT_SUPPORTED, "缺少合成适配器。");
        return new FormalReadPorts(Mode.SYNTHETIC_ISOLATED, adapters);
    }

    public Mode mode() { return mode; }

    private SyntheticAdapters require() {
        if (mode != Mode.SYNTHETIC_ISOLATED || adapters == null) {
            throw new AccessDeniedException(ErrorCode.NOT_SUPPORTED,
                    "正式业务读端口未配置；Gate 0 关闭前不提供生产数据访问。");
        }
        return adapters;
    }

    public Contracts.OrderReadPort purchase() { return require().new PurchaseAdapter(); }
    public Contracts.OrderReadPort sales() { return require().new SalesAdapter(); }
    public Contracts.InventoryReadPort inventory() { return require().new InventoryAdapter(); }
    public Contracts.SettlementReadPort settlement() { return require().new SettlementAdapter(); }
    public Contracts.VoucherReadPort vouchers() { return require().new VoucherAdapter(); }
    public Contracts.InventoryDecisionReadPort decisions() { return require().new DecisionAdapter(); }
}
