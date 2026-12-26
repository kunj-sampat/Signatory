package com.signatory.common;

import com.signatory.security.SecurityUtils;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/**
 * URL-safe Base64 keyset cursor encoder/decoder for (timestamp, UUID) descending pagination.
 * Preserves full nanosecond/microsecond precision to guarantee deterministic tie-breaking.
 */
public final class CursorUtils {

    private CursorUtils() {}

    public static String encode(Instant ts, UUID id) {
        if (ts == null || id == null) {
            return null;
        }
        String raw = ts.getEpochSecond() + "." + ts.getNano() + "|" + id;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    public static CursorPoint decode(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            String decoded = new String(Base64.getUrlDecoder().decode(cursor.trim()), StandardCharsets.UTF_8);
            String[] parts = decoded.split("\\|");
            if (parts.length != 2) {
                throw new IllegalArgumentException("Malformed cursor parts");
            }
            String[] secNano = parts[0].split("\\.");
            if (secNano.length != 2) {
                throw new IllegalArgumentException("Malformed timestamp");
            }
            Instant ts = Instant.ofEpochSecond(Long.parseLong(secNano[0]), Long.parseLong(secNano[1]));
            UUID id = UUID.fromString(parts[1]);
            return new CursorPoint(ts, id);
        } catch (Exception ex) {
            throw new BusinessException("Invalid pagination cursor.");
        }
    }

    public record CursorPoint(Instant timestamp, UUID id) {}
}
