package com.signatory.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.signatory.security.JwtService;
import com.signatory.security.UserPrincipal;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Enforces HTTP Idempotency-Key deduplication on authenticated mutating POST endpoints.
 * Synchronizes concurrent requests sharing the same (companyId, idempotencyKey) so only one
 * invocation executes while simultaneous retries wait and receive the stored status and JSON payload.
 */
public class IdempotencyFilter extends OncePerRequestFilter {

    private static final String HEADER = "Idempotency-Key";
    private static final int MAX_LOCK_ENTRIES = 10_000;

    private final IdempotencyService idempotencyService;
    private final ObjectMapper objectMapper;
    private final ConcurrentHashMap<String, Object> inFlightLocks = new ConcurrentHashMap<>();

    public IdempotencyFilter(IdempotencyService idempotencyService, ObjectMapper objectMapper) {
        this.idempotencyService = idempotencyService;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (!shouldApply(request)) {
            filterChain.doFilter(request, response);
            return;
        }

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof UserPrincipal principal)) {
            filterChain.doFilter(request, response);
            return;
        }

        String rawKey = request.getHeader(HEADER).trim();
        if (rawKey.length() > 128) {
            writeJsonError(response, HttpStatus.BAD_REQUEST, "Idempotency-Key cannot exceed 128 characters.");
            return;
        }

        UUID companyId = principal.companyId();
        boolean isJson = request.getContentType() != null && request.getContentType().toLowerCase().contains("application/json");
        HttpServletRequest reqToPass = request;
        String payloadFingerprint;
        if (isJson) {
            CachedBodyRequest cachedReq = new CachedBodyRequest(request);
            reqToPass = cachedReq;
            payloadFingerprint = request.getMethod() + ":" + request.getRequestURI() + ":" + new String(cachedReq.body, StandardCharsets.UTF_8);
        } else {
            payloadFingerprint = request.getMethod() + ":" + request.getRequestURI() + ":len=" + request.getContentLengthLong();
        }
        String requestHash = JwtService.sha256Hex(payloadFingerprint);

        if (inFlightLocks.size() > MAX_LOCK_ENTRIES) {
            inFlightLocks.clear();
        }
        String lockKey = companyId + ":" + rawKey;
        Object mutex = inFlightLocks.computeIfAbsent(lockKey, k -> new Object());

        synchronized (mutex) {
            try {
                Optional<IdempotencyRecord> existingOpt = idempotencyService.findExisting(companyId, rawKey);
                if (existingOpt.isPresent()) {
                    IdempotencyRecord existing = existingOpt.get();
                    if (!existing.getRequestHash().equals(requestHash)) {
                        writeJsonError(response, HttpStatus.CONFLICT, "Idempotency-Key was already used with a different request payload.");
                        return;
                    }
                    response.setStatus(existing.getStatusCode());
                    response.setHeader("X-Idempotency-Replayed", "true");
                    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                    response.getWriter().write(existing.getResponseJson());
                    return;
                }

                ContentCachingResponseWrapper resWrapper = new ContentCachingResponseWrapper(response);
                filterChain.doFilter(reqToPass, resWrapper);

                int status = resWrapper.getStatus();
                byte[] bodyBytes = resWrapper.getContentAsByteArray();
                String bodyStr = new String(bodyBytes, StandardCharsets.UTF_8);

                if (status >= 200 && status < 300) {
                    idempotencyService.saveRecord(
                            companyId,
                            rawKey,
                            request.getMethod(),
                            truncate(request.getRequestURI(), 255),
                            requestHash,
                            status,
                            bodyStr
                    );
                }
                resWrapper.copyBodyToResponse();
            } finally {
                inFlightLocks.remove(lockKey, mutex);
            }
        }
    }

    private boolean shouldApply(HttpServletRequest request) {
        if (!"POST".equalsIgnoreCase(request.getMethod())) {
            return false;
        }
        String key = request.getHeader(HEADER);
        if (key == null || key.isBlank()) {
            return false;
        }
        String uri = request.getRequestURI();
        return uri.startsWith("/api/v1/") && !uri.startsWith("/api/v1/auth/");
    }

    private void writeJsonError(HttpServletResponse response, HttpStatus status, String message) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(), ApiResponse.error(message, null));
    }

    private String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    private static final class CachedBodyRequest extends HttpServletRequestWrapper {
        private final byte[] body;

        CachedBodyRequest(HttpServletRequest request) throws IOException {
            super(request);
            this.body = request.getInputStream().readAllBytes();
        }

        @Override
        public ServletInputStream getInputStream() {
            ByteArrayInputStream bais = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override public boolean isFinished() { return bais.available() == 0; }
                @Override public boolean isReady() { return true; }
                @Override public void setReadListener(ReadListener readListener) {}
                @Override public int read() { return bais.read(); }
            };
        }

        @Override
        public BufferedReader getReader() {
            return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
        }
    }
}
