package com.billing.trade.service;

import com.billing.infra.BusinessException;
import com.billing.trade.repository.TradeAccountingSettingRepository;
import java.util.Objects;

/** F4 会计政策状态边界：测试/管理/正式三分，未确认不得用于法定报表。 */
public final class TradeAccountingPolicyService {

    public enum Status {
        TEST, MANAGEMENT, CONFIRMED
    }

    private final TradeAccountingSettingRepository settings;

    public TradeAccountingPolicyService(TradeAccountingSettingRepository settings) {
        this.settings = Objects.requireNonNull(settings);
    }

    public PolicySnapshot current() {
        String version = settings.get("accounting.policy.version")
                .orElse("TEST_POLICY_V1");
        String raw = settings.get("accounting.policy.status").orElse("TEST");
        Status status;
        try {
            status = Status.valueOf(raw);
        } catch (IllegalArgumentException e) {
            status = Status.TEST;
        }
        return new PolicySnapshot(version, status, status == Status.CONFIRMED);
    }

    public void requireConfirmedForStatutory() {
        PolicySnapshot policy = current();
        if (!policy.statutoryAllowed()) {
            throw new BusinessException("会计政策未正式确认（当前 " + policy.version()
                    + " / " + policy.status() + "），不能生成/宣称法定报表。");
        }
    }

    public record PolicySnapshot(String version, Status status, boolean statutoryAllowed) {
    }
}
