package com.signatory.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.signatory.common.ApiResponse;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private static final long WINDOW_MS = 60_000L;
    private static final int MAX_BUCKETS = 20_000;

    private final ObjectMapper objectMapper;
    private final ConcurrentHashMap<String, WindowCounter> buckets = new ConcurrentHashMap<>();

    public RateLimitFilter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String path = request.getRequestURI();
        int limit = resolveLimit(path, request.getMethod());
        if (limit <= 0) {
            filterChain.doFilter(request, response);
            return;
        }

        if (buckets.size() > MAX_BUCKETS) {
            long cutoff = System.currentTimeMillis() - WINDOW_MS;
            buckets.entrySet().removeIf(entry -> entry.getValue().windowStart < cutoff);
        }

        String clientKey = resolveClientIp(request) + ":" + path;
        long now = System.currentTimeMillis();
        WindowCounter counter = buckets.compute(clientKey, (k, existing) -> {
            if (existing == null || now - existing.windowStart >= WINDOW_MS) {
                return new WindowCounter(now);
            }
            return existing;
        });

        int count = counter.count.incrementAndGet();
        response.setHeader("X-RateLimit-Limit", String.valueOf(limit));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(Math.max(0, limit - count)));

        if (count > limit) {
            long retryAfterSeconds = Math.max(1L, (WINDOW_MS - (now - counter.windowStart)) / 1000L);
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setHeader("Retry-After", String.valueOf(retryAfterSeconds));
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            objectMapper.writeValue(
                    response.getWriter(),
                    ApiResponse.error("Too many requests. Please wait before trying again.", Map.of("retryAfterSeconds", retryAfterSeconds))
            );
            return;
        }

        filterChain.doFilter(request, response);
    }

    private int resolveLimit(String path, String method) {
        if ("/api/v1/health".equals(path)) {
            return 0;
        }
        if ("/api/v1/auth/login".equals(path) && "POST".equalsIgnoreCase(method)) {
            return 30;
        }
        if ("/api/v1/auth/verify-otp".equals(path) && "POST".equalsIgnoreCase(method)) {
            return 30;
        }
        if ("/api/v1/auth/register".equals(path) && "POST".equalsIgnoreCase(method)) {
            return 6;
        }
        if ("/api/v1/auth/resend-verification".equals(path) && "POST".equalsIgnoreCase(method)) {
            return 5;
        }
        if ("/api/v1/auth/forgot-password".equals(path) && "POST".equalsIgnoreCase(method)) {
            return 5;
        }
        if ("/api/v1/auth/reset-password".equals(path) && "POST".equalsIgnoreCase(method)) {
            return 10;
        }
        if (path.startsWith("/api/v1/signatures/public/")) {
            return 30;
        }
        if (path.startsWith("/api/v1/auth/")) {
            return 25;
        }
        if (path.startsWith("/api/v1/")) {
            return 180;
        }
        return 0;
    }

    private String resolveClientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    private static final class WindowCounter {
        final long windowStart;
        final AtomicInteger count = new AtomicInteger(0);

        WindowCounter(long windowStart) {
            this.windowStart = windowStart;
        }
    }
}
