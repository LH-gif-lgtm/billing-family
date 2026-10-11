package com.billing.service.validation;

import com.billing.domain.Money;
import java.time.LocalDateTime;

/**
 * 通用字段校验规则（名称长度、备注长度、时间范围等）。
 *
 * <p>集中在这里的原因：同一条规则（如"名称最多 30 字"）在账户、分类、成员三处都要用，
 * 各写一份就会出现"账户允许 30 字、分类允许 50 字、数据库 CHECK 是 30"这类不一致——
 * 而这类不一致的表现是"界面接受、保存时报数据库错误"，很难解释给用户听。
 * 因此这里的上限与数据库 CHECK 一一对应（见 docs/DATABASE_DESIGN.md §3）。
 */
public final class Validators {

    /** 名称上限（与 `account.name` / `category.name` / `member.name` 的 CHECK 一致）。 */
    public static final int MAX_NAME_LENGTH = 30;

    /** 备注上限（与各表 `remark` 的 CHECK 一致）。 */
    public static final int MAX_REMARK_LENGTH = 200;

    /** 规则名称上限（固定账单、导入配置档案）。 */
    public static final int MAX_LONG_NAME_LENGTH = 60;

    /** 输入缺失。 */
    public static final String FIELD_NAME = "name";
    /** 备注字段。 */
    public static final String FIELD_REMARK = "remark";
    /** 金额字段。 */
    public static final String FIELD_AMOUNT = "amount";
    /** 时间字段。 */
    public static final String FIELD_TIME = "time";

    private Validators() {
    }

    /** 校验必填名称：非空、去空白后长度 1..maxLength。 */
    public static void name(ValidationResult result, String value, String label, int maxLength) {
        if (value == null || value.isBlank()) {
            result.reject(FIELD_NAME, String.format("请填写%s", label));
            return;
        }
        String trimmed = value.strip();
        if (trimmed.length() > maxLength) {
            result.reject(FIELD_NAME, String.format("%s最多 %d 个字（当前 %d 个）",
                    label, maxLength, trimmed.length()));
        }
    }

    /** 校验名称（使用默认上限）。 */
    public static void name(ValidationResult result, String value, String label) {
        name(result, value, label, MAX_NAME_LENGTH);
    }

    /** 校验备注长度：允许为空；非空时不得超长。 */
    public static void remark(ValidationResult result, String value) {
        if (value != null && value.strip().length() > MAX_REMARK_LENGTH) {
            result.reject(FIELD_REMARK, String.format("备注最多 %d 个字（当前 %d 个）",
                    MAX_REMARK_LENGTH, value.strip().length()));
        }
    }

    /**
     * 校验记账金额：必须大于 0 且不超过单笔上限（BR-101/BR-103）。
     *
     * <p>领域对象（{@link Money}）本身也能校验，但那时抛的是领域异常、没有字段信息；
     * 界面需要知道"是金额框错了"，所以这里再按字段收集一次。
     */
    public static void amount(ValidationResult result, Money value) {
        if (value == null) {
            result.reject(FIELD_AMOUNT, "请填写金额");
            return;
        }
        if (!value.isPositive()) {
            result.reject(FIELD_AMOUNT, "金额必须大于 0");
            return;
        }
        if (Math.abs(value.toMinor()) > Money.MAX_TXN_MINOR) {
            result.reject(FIELD_AMOUNT, String.format("单笔金额不能超过 %s",
                    Money.ofMinor(Money.MAX_TXN_MINOR).format()));
        }
    }

    /** 校验账单时间：必填，且精确到秒（与数据库存储精度一致）。 */
    public static void txnTime(ValidationResult result, LocalDateTime value) {
        if (value == null) {
            result.reject(FIELD_TIME, "请选择时间");
        }
    }

    /** 校验日期区间顺序。 */
    public static void dateRange(ValidationResult result, LocalDateTime from, LocalDateTime to) {
        if (from != null && to != null && from.isAfter(to)) {
            result.reject(FIELD_TIME, "开始时间不能晚于结束时间");
        }
    }
}
