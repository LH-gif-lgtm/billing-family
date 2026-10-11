package com.billing.security;

import com.billing.infra.BusinessException;

public final class AccessDeniedException extends BusinessException {
    public AccessDeniedException() {
        super("你没有权限查看或修改这项家庭财务数据。", "如确有需要，请由数据所有者明确授权。");
    }
}
