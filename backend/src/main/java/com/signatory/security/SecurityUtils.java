package com.signatory.security;

import com.signatory.common.ForbiddenException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Set;
import java.util.UUID;

public final class SecurityUtils {

    private SecurityUtils() {}

    public static UserPrincipal currentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof UserPrincipal principal)) {
            throw new ForbiddenException("Authentication required.");
        }
        return principal;
    }

    public static UUID currentUserId() {
        return currentUser().userId();
    }

    public static UUID currentCompanyId() {
        return currentUser().companyId();
    }

    public static String currentRole() {
        return currentUser().role();
    }

    public static boolean hasAnyRole(String... roles) {
        String current = currentRole();
        return Set.of(roles).contains(current);
    }

    public static void requireAnyRole(String... roles) {
        if (!hasAnyRole(roles)) {
            throw new ForbiddenException("Insufficient permissions.");
        }
    }
}
