package com.signatory.auth;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {
    Optional<RefreshToken> findByTokenHash(String tokenHash);

    Optional<RefreshToken> findByIdAndUserIdAndCompanyId(UUID id, UUID userId, UUID companyId);

    List<RefreshToken> findByUserIdAndCompanyIdAndRevokedFalseAndExpiresAtAfterOrderByCreatedAtDesc(
            UUID userId, UUID companyId, Instant now
    );

    @Modifying
    @Query("UPDATE RefreshToken r SET r.revoked = true, r.revokedAt = CURRENT_TIMESTAMP WHERE r.userId = :userId AND r.revoked = false")
    void revokeAllForUser(@Param("userId") UUID userId);

    @Modifying
    @Query("UPDATE RefreshToken r SET r.revoked = true, r.revokedAt = CURRENT_TIMESTAMP WHERE r.tokenFamily = :familyId AND r.revoked = false")
    void revokeFamily(@Param("familyId") UUID familyId);

    @Modifying
    @Query("DELETE FROM RefreshToken r WHERE r.expiresAt < :cutoff OR (r.revoked = true AND r.revokedAt < :cutoff)")
    int purgeExpiredBefore(@Param("cutoff") Instant cutoff);
}
