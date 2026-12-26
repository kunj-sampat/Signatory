package com.signatory.auth;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface OtpCodeRepository extends JpaRepository<OtpCode, UUID> {

    Optional<OtpCode> findTopByEmailIgnoreCaseAndPurposeOrderByCreatedAtDesc(String email, String purpose);

    @Modifying
    @Query("UPDATE OtpCode o SET o.used = true WHERE LOWER(o.email) = LOWER(:email) AND o.purpose = :purpose AND o.used = false")
    int invalidateActiveOtps(@Param("email") String email, @Param("purpose") String purpose);
}
