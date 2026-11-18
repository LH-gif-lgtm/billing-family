package com.billing.security;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 当前桌面进程唯一的身份上下文。切换身份时先清空所有敏感状态，再发布新身份。
 */
public final class SecuritySession {
    private static final Logger log = LoggerFactory.getLogger(SecuritySession.class);

    private final AuthenticationService authentication;
    private final List<Runnable> clearListeners = new CopyOnWriteArrayList<>();
    private final List<Runnable> permissionListeners = new CopyOnWriteArrayList<>();
    private final AtomicLong generation = new AtomicLong();
    private final AtomicLong permissionGeneration = new AtomicLong();
    private volatile AccessContext current;

    public SecuritySession(AuthenticationService authentication) {
        this.authentication = authentication;
    }

    public AccessContext requireCurrent() {
        AccessContext context = current;
        authentication.requireActiveSession(context);
        return context;
    }

    public AccessContext currentOrNull() { return current; }
    public long generation() { return generation.get(); }

    /** 权限/授权数据版本；grant/revoke 成功后递增，页面据此主动失效旧快照。 */
    public long permissionGeneration() { return permissionGeneration.get(); }

    /** 本进程内授权发生变化（grant/revoke）后通知已注册的敏感页面。 */
    public void notifyPermissionsChanged() {
        permissionGeneration.incrementAndGet();
        // 授权写入已经成功，某个页面刷新失败不能反过来把保存结果报成失败。
        // 各监听器自行负责界面状态；这里只记日志并继续通知其余页面。
        for (Runnable listener : permissionListeners) {
            try {
                listener.run();
            } catch (RuntimeException failure) {
                log.warn("权限变更后的页面刷新失败：{}", failure.toString());
            }
        }
    }

    public AutoCloseable onPermissionChanged(Runnable listener) {
        permissionListeners.add(listener);
        return () -> permissionListeners.remove(listener);
    }

    public void switchTo(AccessContext next) {
        authentication.requireActiveSession(next);
        clearSensitiveState();
        current = next;
    }

    /**
     * 成员切换并吊销发起者会话（R-P2-6 D1）。
     *
     * <p>两级失败阶梯（fail-safe）：① {@code switchTo(next)} 失败时 current 与数据库
     * 均保持原状（异常向上抛出，previous 未被吊销）；② 切换成功后 {@code revoker}
     * 吊销 previous 失败时，先回滚到 previous（其会话仍有效，可过校验），回滚亦失败则
     * 置为未登录（fail-closed），随后将原始异常向上抛出——绝不出现"current=next 而
     * UI 停留在 previous"的静默不一致。
     *
     * @param revoker 发起者会话的吊销操作（生产方为 {@code authenticationService::logout}，
     *                按 sessionId 精确吊销单行；不得替换为按身份批量吊销）
     */
    public void switchAndRevoke(java.util.function.Consumer<AccessContext> revoker,
                                AccessContext next) {
        java.util.Objects.requireNonNull(revoker, "revoker");
        AccessContext previous = current;
        switchTo(next);
        try {
            revoker.accept(previous);
        } catch (RuntimeException failure) {
            try {
                switchTo(previous);
            } catch (RuntimeException rollbackFailure) {
                current = null;
                generation.incrementAndGet();
                clearListeners.forEach(Runnable::run);
            }
            throw failure;
        }
    }

    /** Replace the current session after a successful second-factor prompt without clearing pages. */
    public void adoptReverified(AccessContext verified) {
        authentication.requireActiveSession(verified);
        AccessContext previous = current;
        current = verified;
        authentication.logout(previous);
    }

    public void logout() {
        AccessContext previous = current;
        current = null;
        generation.incrementAndGet();
        clearListeners.forEach(Runnable::run);
        authentication.logout(previous);
    }

    public AutoCloseable onClearSensitiveState(Runnable listener) {
        clearListeners.add(listener);
        return () -> clearListeners.remove(listener);
    }

    private void clearSensitiveState() {
        current = null;
        generation.incrementAndGet();
        clearListeners.forEach(Runnable::run);
    }
}
