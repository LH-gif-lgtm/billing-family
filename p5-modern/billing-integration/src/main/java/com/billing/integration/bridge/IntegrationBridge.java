package com.billing.integration.bridge;

import static com.billing.integration.contract.Contracts.*;

import com.billing.integration.contract.Contracts.Module;
import com.billing.integration.synthetic.SyntheticAdapters;
import com.billing.integration.synthetic.SyntheticSessions;
import java.util.List;

/**
 * R13 正式集成桥接：页面只通过 ReadPort 访问数据；默认不提供生产数据源，
 * 未配置时失败关闭，绝不自动回退真实数据或合成替代生产。
 */
public final class IntegrationBridge {
    public enum Mode { SYNTHETIC_ISOLATED, PRODUCTION_UNCONFIGURED }

    public record PageSpec(String id, String title, Module module, boolean productionRequired) {}

    public static final List<PageSpec> PAGES = List.of(
            new PageSpec("dashboard", "经营首页", Module.INVENTORY, false),
            new PageSpec("reports", "专业报表", Module.REPORTS, false),
            new PageSpec("decisions", "智能库存", Module.DECISIONS, false),
            new PageSpec("vouchers", "凭证", Module.SETTLEMENT, false),
            new PageSpec("funds", "资金与往来", Module.SETTLEMENT, false));

    private final Mode mode;
    private final SessionStore sessions;
    private final SyntheticAdapters synthetic;

    private IntegrationBridge(Mode mode, SessionStore sessions, SyntheticAdapters synthetic) {
        this.mode = mode;
        this.sessions = sessions;
        this.synthetic = synthetic;
    }

    /** 隔离合成模式：仅用于演示与测试，必须显式传入合成适配器。 */
    public static IntegrationBridge synthetic(SessionStore sessions, SyntheticAdapters adapters) {
        if (sessions == null || adapters == null) {
            throw new AccessDeniedException(ErrorCode.NOT_SUPPORTED, "隔离合成模式缺少会话或适配器。");
        }
        return new IntegrationBridge(Mode.SYNTHETIC_ISOLATED, sessions, adapters);
    }

    /** Gate 0 前的默认状态：未配置生产数据源，任何页面读取都拒绝。 */
    public static IntegrationBridge productionUnconfigured() {
        return new IntegrationBridge(Mode.PRODUCTION_UNCONFIGURED, null, null);
    }

    public Mode mode() { return mode; }

    public PageSpec requirePage(String pageId) {
        var page = PAGES.stream().filter(item -> item.id().equals(pageId)).findFirst()
                .orElseThrow(() -> new AccessDeniedException(ErrorCode.NOT_FOUND, "页面不存在：" + pageId));
        if (mode != Mode.SYNTHETIC_ISOLATED) {
            throw new AccessDeniedException(ErrorCode.NOT_SUPPORTED,
                    "正式数据提供器未配置；Gate 0 关闭前不提供生产数据访问。");
        }
        SyntheticSessions.require(sessions, page.module(), null, false, false);
        return page;
    }

    public SyntheticAdapters adapters() {
        if (mode != Mode.SYNTHETIC_ISOLATED || synthetic == null) {
            throw new AccessDeniedException(ErrorCode.NOT_SUPPORTED, "没有可用的数据提供器。");
        }
        return synthetic;
    }

    /** 页面读取统一入口：不存在任何隐式回退路径。 */
    public Object data(String pageId) {
        requirePage(pageId);
        return adapters();
    }
}
