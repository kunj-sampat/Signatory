package com.signatory.security;

import java.util.UUID;

public record UserPrincipal(
        UUID userId,
        UUID companyId,
        String email,
        String fullName,
        String role
) {}
