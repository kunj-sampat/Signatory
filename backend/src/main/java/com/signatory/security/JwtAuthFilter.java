package com.signatory.security;

import com.signatory.integration.WorkspaceApiKey;
import com.signatory.integration.WorkspaceApiKeyRepository;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Instant;
import java.util.List;

@Component
public class JwtAuthFilter extends OncePerRequestFilter {

    private final JwtService jwtService;
    private final WorkspaceApiKeyRepository apiKeyRepository;

    public JwtAuthFilter(JwtService jwtService, WorkspaceApiKeyRepository apiKeyRepository) {
        this.jwtService = jwtService;
        this.apiKeyRepository = apiKeyRepository;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
        String apiKeyHeader = request.getHeader("X-API-Key");

        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            String token = authHeader.substring(7).trim();
            if (!token.isEmpty()) {
                try {
                    UserPrincipal principal = jwtService.parseAccessToken(token);
                    setAuth(principal);
                } catch (JwtException | IllegalArgumentException ignored) {
                    SecurityContextHolder.clearContext();
                }
            }
        } else if (apiKeyHeader != null && !apiKeyHeader.isBlank()) {
            authenticateApiKey(apiKeyHeader.trim());
        }

        filterChain.doFilter(request, response);
    }

    private void authenticateApiKey(String rawKey) {
        String hash = JwtService.sha256Hex(rawKey);
        WorkspaceApiKey key = apiKeyRepository.findByKeyHash(hash).orElse(null);
        if (key == null || key.getRevokedAt() != null) {
            return;
        }
        Instant now = Instant.now();
        if (key.getExpiresAt() != null && key.getExpiresAt().isBefore(now)) {
            return;
        }

        List<String> scopes = key.getScopes() != null ? key.getScopes() : List.of("READ");
        String effectiveRole = "VIEWER";
        if (scopes.contains("ADMIN")) {
            effectiveRole = "ADMIN";
        } else if (scopes.contains("WRITE")) {
            effectiveRole = "LEGAL_MANAGER";
        }

        key.setLastUsedAt(now);
        apiKeyRepository.save(key);

        UserPrincipal principal = new UserPrincipal(
                key.getCreatedBy(),
                key.getCompanyId(),
                "apikey:" + key.getKeyPrefix(),
                key.getName(),
                effectiveRole
        );
        setAuth(principal);
    }

    private void setAuth(UserPrincipal principal) {
        var authority = new SimpleGrantedAuthority("ROLE_" + principal.role());
        var authentication = new UsernamePasswordAuthenticationToken(
                principal, null, List.of(authority)
        );
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }
}
