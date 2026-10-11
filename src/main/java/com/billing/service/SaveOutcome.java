package com.billing.service;

import com.billing.domain.TxnView;
import java.util.List;

/**
 * 记账结果：要么已保存，要么"需要用户确认后才能保存"。
 *
 * <p>把"需要确认"做成<b>返回值</b>而不是异常，是因为它不是错误：账单本身没有问题，
 * 只是看起来可疑（金额异常大、日期不合常理、像重复记账、会把余额变成负数）。
 * 用异常表达会让调用方写成 try/catch 并容易把"可疑"与"非法"混为一谈（G-09/G-11/G-12/G-17）。
 *
 * @param txnId          已保存时的账单 id；未保存时为 0
 * @param alreadySaved   是否命中幂等令牌（重复提交）：true 表示"这笔早就保存过了"，
 *                       界面应提示"已保存"而不是"保存失败"（G-07）
 * @param warnings       需要用户确认的警示；为空表示无需确认
 */
public record SaveOutcome(long txnId, boolean alreadySaved, List<Warning> warnings) {

    public SaveOutcome {
        warnings = List.copyOf(warnings);
    }

    /** 保存成功。 */
    public static SaveOutcome saved(long txnId) {
        return new SaveOutcome(txnId, false, List.of());
    }

    /** 命中幂等令牌：重复提交被拦截，返回原来那笔账单的 id。 */
    public static SaveOutcome duplicateSubmission(long existingTxnId) {
        return new SaveOutcome(existingTxnId, true, List.of());
    }

    /** 需要用户确认：本次<b>不写库</b>，界面确认后再提交一次。 */
    public static SaveOutcome needsConfirmation(List<Warning> warnings) {
        return new SaveOutcome(0L, false, warnings);
    }

    public boolean isSaved() {
        return txnId > 0;
    }

    public boolean isNeedsConfirmation() {
        return !isSaved() && !warnings.isEmpty();
    }

    /** 一句话摘要，便于日志与测试断言。 */
    public String describe() {
        if (alreadySaved) {
            return "已保存过（重复提交被拦截），账单 " + txnId;
        }
        if (isSaved()) {
            return "已保存，账单 " + txnId;
        }
        return "需要确认：" + warnings.size() + " 项";
    }

    /**
     * 警示条目。
     *
     * @param kind    警示类型（界面据此决定图标与按钮文案）
     * @param message 说人话的说明，可直接展示
     * @param related 相关账单（疑似重复时用于展示"可能是这一笔"）
     */
    public record Warning(Kind kind, String message, TxnView related) {

        /** 警示类型。 */
        public enum Kind {
            /** 疑似重复记账（G-09）。 */
            DUPLICATE("可能重复"),
            /** 金额异常大（G-11）。 */
            ABNORMAL_AMOUNT("金额偏大"),
            /** 日期不合常理（G-12）。 */
            ABNORMAL_DATE("日期异常"),
            /** 会使账户余额变成负数（G-17）。 */
            NEGATIVE_BALANCE("余额将转负");

            private final String label;

            Kind(String label) {
                this.label = label;
            }

            public String label() {
                return label;
            }
        }

        public static Warning of(Kind kind, String message) {
            return new Warning(kind, message, null);
        }

        public static Warning duplicate(String message, TxnView related) {
            return new Warning(Kind.DUPLICATE, message, related);
        }
    }
}
