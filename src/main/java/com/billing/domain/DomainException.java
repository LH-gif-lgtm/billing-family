package com.billing.domain;

import com.billing.infra.AppException;
import java.util.List;

/**
 * 领域规则被违反时抛出（金额非法、日期非法、字段组合非法等）。
 *
 * <p>与 {@code DbException} 的分工：本异常表示"输入或业务规则不允许"，数据库层压根不会被执行到；
 * {@code DbException} 表示"数据库层出了问题"。两者的用户文案都必须是可直接展示的中文。
 */
public class DomainException extends AppException {

    private static final long serialVersionUID = 1L;

    public DomainException(String userMessage) {
        super(userMessage);
    }

    public DomainException(String userMessage, List<String> suggestions) {
        super(userMessage, suggestions, null, null);
    }
}
