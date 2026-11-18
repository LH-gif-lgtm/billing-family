package com.billing.security;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 授权写入成功后的页面刷新不能反过来影响保存结果。
 *
 * <p>库存权限页在保存成功后会通过 {@code notifyPermissionsChanged()} 通知当前页面刷新。
 * 如果某个页面恰好加载失败并抛异常，旧实现会把异常继续抛回保存按钮，
 * 用户看到“保存失败”，但数据库里权限其实已经写入，造成“重试也说不清”的状态。
 */
class SecuritySessionListenerTest {

    @Test
    @DisplayName("一个权限监听器抛异常时，其余监听器仍收到通知且通知方法不向外抛")
    void brokenPermissionListenerDoesNotBlockOthers() {
        SecuritySession session = new SecuritySession(null);
        AtomicInteger healthyCalls = new AtomicInteger();
        session.onPermissionChanged(() -> {
            throw new IllegalStateException("页面刷新失败（测试注入）");
        });
        session.onPermissionChanged(healthyCalls::incrementAndGet);

        assertDoesNotThrow(session::notifyPermissionsChanged);
        assertEquals(1, healthyCalls.get(), "坏监听器不能阻断其他页面的权限失效通知");
        assertEquals(1, session.permissionGeneration(), "权限版本仍应递增");
    }
}
