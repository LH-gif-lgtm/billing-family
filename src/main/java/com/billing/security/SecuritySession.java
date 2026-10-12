package com.billing.security;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 当前桌面进程唯一的身份上下文。切换身份时先清空所有敏感状态，再发布新身份。
 */
public final class SecuritySession {
    private final AuthenticationService authentication;
    private final List<Runnable> clearListeners = new CopyOnWriteArrayList<>();
    private final AtomicLong generation = new AtomicLong();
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

    public void switchTo(AccessContext next) {
        authentication.requireActiveSession(next);
        clearSensitiveState();
        current = next;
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
