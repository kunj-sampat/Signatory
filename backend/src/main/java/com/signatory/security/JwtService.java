package com.signatory.security;

import com.signatory.config.AppProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Date;
import java.util.HexFormat;
import java.util.UUID;

@Service
public class JwtService {

    private final SecretKey signingKey;
    private final int accessTokenTtlMinutes;
    private final SecureRandom secureRandom = new SecureRandom();

    public JwtService(AppProperties properties) {
        byte[] keyBytes = properties.security().jwtSecret().getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < 32) {
            throw new IllegalStateException("JWT secret must be at least 32 bytes");
        }
        this.signingKey = Keys.hmacShaKeyFor(keyBytes);
        this.accessTokenTtlMinutes = properties.security().accessTokenTtlMinutes();
    }

    public String generateAccessToken(UserPrincipal principal) {
        return generateTokenWithTtl(principal, accessTokenTtlMinutes, null, "ACCESS");
    }

    public String generateImpersonationToken(UserPrincipal targetPrincipal, UUID impersonatedByAdminId, int ttlMinutes) {
        return generateTokenWithTtl(targetPrincipal, Math.max(1, Math.min(ttlMinutes, 15)), impersonatedByAdminId, "ACCESS");
    }

    /** Generates a short-lived 5-minute 2FA pending challenge token (cannot access API resources). */
    public String generatePending2faToken(UserPrincipal principal) {
        return generateTokenWithTtl(principal, 5, null, "PENDING_2FA");
    }

    private String generateTokenWithTtl(UserPrincipal principal, int ttlMinutes, UUID impersonatedBy, String tokenType) {
        Instant now = Instant.now();
        Instant expiry = now.plus(ttlMinutes, ChronoUnit.MINUTES);
        var builder = Jwts.builder()
                .subject(principal.userId().toString())
                .claim("cid", principal.companyId().toString())
                .claim("email", principal.email())
                .claim("name", principal.fullName())
                .claim("role", principal.role())
                .claim("type", tokenType)
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiry))
                .signWith(signingKey);
        if (impersonatedBy != null) {
            builder.claim("impBy", impersonatedBy.toString());
        }
        return builder.compact();
    }

    public UserPrincipal parseAccessToken(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(signingKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();

        String tokenType = claims.get("type", String.class);
        if ("PENDING_2FA".equals(tokenType)) {
            throw new io.jsonwebtoken.JwtException("Pending 2FA token cannot be used as an API access token.");
        }

        return new UserPrincipal(
                UUID.fromString(claims.getSubject()),
                UUID.fromString(claims.get("cid", String.class)),
                claims.get("email", String.class),
                claims.get("name", String.class),
                claims.get("role", String.class)
        );
    }

    public UserPrincipal parsePending2faToken(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(signingKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();

        String tokenType = claims.get("type", String.class);
        if (!"PENDING_2FA".equals(tokenType)) {
            throw new io.jsonwebtoken.JwtException("Invalid pending 2FA challenge token.");
        }

        return new UserPrincipal(
                UUID.fromString(claims.getSubject()),
                UUID.fromString(claims.get("cid", String.class)),
                claims.get("email", String.class),
                claims.get("name", String.class),
                claims.get("role", String.class)
        );
    }

    public String generateOpaqueToken() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
