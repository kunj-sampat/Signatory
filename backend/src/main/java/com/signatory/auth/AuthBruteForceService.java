package com.signatory.auth;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.signatory.common.RateLimitExceededException;
import org.springframework.stereotype.Service;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.TimeUnit;

/**
 * Caffeine-backed rolling-window brute-force limiter tracking failed login & OTP attempts
 * by BOTH client IP address and target email/account (max 5 failed attempts per 15 minutes).
 * Once exceeded, rejects the 6th+ attempt with HTTP 429 + Retry-After until oldest failure ages out
 * or until successful authentication resets counters.
 */
@Service
public class AuthBruteForceService {

    public static final int MAX_FAILED_ATTEMPTS = 5;
    public static final long WINDOW_MS = 15 * 60_000L;

    private final Cache<String, Deque<Long>> ipFailures = Caffeine.newBuilder()
            .expireAfterWrite(15, TimeUnit.MINUTES)
            .maximumSize(50_000)
            .build();

    private final Cache<String, Deque<Long>> emailFailures = Caffeine.newBuilder()
            .expireAfterWrite(15, TimeUnit.MINUTES)
            .maximumSize(50_000)
            .build();

    public void checkAllowed(String clientIp, String email) {
        long now = System.currentTimeMillis();
        long waitSecIp = secondsBlocked(ipFailures, normalizeIp(clientIp), now);
        long waitSecEmail = secondsBlocked(emailFailures, normalizeEmail(email), now);
        long retryAfter = Math.max(waitSecIp, waitSecEmail);
        if (retryAfter > 0) {
            throw new RateLimitExceededException(
                    "Too many failed authentication attempts. Please wait " + retryAfter + " seconds before trying again.",
                    retryAfter
            );
        }
    }

    public void recordFailure(String clientIp, String email) {
        long now = System.currentTimeMillis();
        addFailure(ipFailures, normalizeIp(clientIp), now);
        addFailure(emailFailures, normalizeEmail(email), now);
    }

    public void reset(String clientIp, String email) {
        String ipKey = normalizeIp(clientIp);
        if (ipKey != null) ipFailures.invalidate(ipKey);
        String emailKey = normalizeEmail(email);
        if (emailKey != null) emailFailures.invalidate(emailKey);
    }

    private long secondsBlocked(Cache<String, Deque<Long>> cache, String key, long now) {
        if (key == null) return 0;
        Deque<Long> deque = cache.getIfPresent(key);
        if (deque == null) return 0;
        synchronized (deque) {
            prune(deque, now);
            if (deque.size() < MAX_FAILED_ATTEMPTS) {
                return 0;
            }
            Long oldest = deque.peekFirst();
            if (oldest == null) return 1;
            long remainingMs = Math.max(1000L, (oldest + WINDOW_MS) - now);
            return (long) Math.ceil(remainingMs / 1000.0);
        }
    }

    private void addFailure(Cache<String, Deque<Long>> cache, String key, long now) {
        if (key == null) return;
        Deque<Long> deque = cache.get(key, k -> new ArrayDeque<>());
        synchronized (deque) {
            prune(deque, now);
            deque.addLast(now);
        }
    }

    private void prune(Deque<Long> deque, long now) {
        long cutoff = now - WINDOW_MS;
        while (!deque.isEmpty() && deque.peekFirst() < cutoff) {
            deque.removeFirst();
        }
    }

    private String normalizeIp(String ip) {
        return (ip == null || ip.isBlank()) ? null : ip.trim();
    }

    private String normalizeEmail(String email) {
        return (email == null || email.isBlank()) ? null : email.trim().toLowerCase();
    }
}
