package com.signatory.security;

import java.util.UUID;

/**
 * Thread-local holder carrying explicit PostgreSQL RLS session context
 * (either an authenticated/bound tenant UUID or an explicit trusted system-scope bypass
 * for background schedulers, startup seeding, and pre-auth endpoints).
 */
public final class TenantRlsContext {

    private static final ThreadLocal<UUID> BOUND_COMPANY = new ThreadLocal<>();
    private static final ThreadLocal<Integer> SYSTEM_BYPASS_DEPTH = ThreadLocal.withInitial(() -> 0);

    private TenantRlsContext() {}

    public static void setCompanyId(UUID companyId) {
        BOUND_COMPANY.set(companyId);
    }

    public static UUID getBoundCompanyId() {
        return BOUND_COMPANY.get();
    }

    public static void clearCompanyId() {
        BOUND_COMPANY.remove();
    }

    public static void enterSystemScope() {
        SYSTEM_BYPASS_DEPTH.set(SYSTEM_BYPASS_DEPTH.get() + 1);
    }

    public static void exitSystemScope() {
        int next = SYSTEM_BYPASS_DEPTH.get() - 1;
        if (next <= 0) {
            SYSTEM_BYPASS_DEPTH.remove();
        } else {
            SYSTEM_BYPASS_DEPTH.set(next);
        }
    }

    public static boolean isSystemBypassActive() {
        return SYSTEM_BYPASS_DEPTH.get() > 0;
    }

    public static <T> T runInSystemScope(java.util.function.Supplier<T> action) {
        enterSystemScope();
        try {
            return action.get();
        } finally {
            exitSystemScope();
        }
    }

    public static void runInSystemScopeVoid(Runnable action) {
        enterSystemScope();
        try {
            action.run();
        } finally {
            exitSystemScope();
        }
    }
}
