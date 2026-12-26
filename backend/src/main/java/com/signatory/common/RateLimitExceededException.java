package com.signatory.common;

/**
 * Thrown when an authentication endpoint exceeds the allowed failure window (5 attempts / 15 min)
 * so GlobalExceptionHandler returns HTTP 429 Too Many Requests with a Retry-After header.
 */
public class RateLimitExceededException extends RuntimeException {

    private final long retryAfterSeconds;

    public RateLimitExceededException(String message, long retryAfterSeconds) {
        super(message);
        this.retryAfterSeconds = Math.max(1L, retryAfterSeconds);
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
