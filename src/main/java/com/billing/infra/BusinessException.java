package com.billing.infra;

import java.util.List;

/**
 * 业务规则不允许（输入本身合法）。
 *
 * <p>例如："该分类已被 128 笔账单使用，无法删除，可以改为停用"——用户输入没错，
 * 是业务规则决定了这条路走不通。因此这类异常必须带上<b>出路</b>（{@link #suggestions()}），
 * 否则用户只知道"不行"，不知道"那该怎么办"。
 */
public class BusinessException extends AppException {

    private static final long serialVersionUID = 1L;

    public BusinessException(String userMessage) {
        super(userMessage);
    }

    public BusinessException(String userMessage, String suggestion) {
        super(userMessage, List.of(suggestion), null, null);
    }

    public BusinessException(String userMessage, List<String> suggestions) {
        super(userMessage, suggestions, null, null);
    }
}
