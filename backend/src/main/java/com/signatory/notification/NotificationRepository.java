package com.signatory.notification;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface NotificationRepository extends JpaRepository<Notification, UUID> {

    @Query("""
            SELECT n FROM Notification n
            WHERE n.companyId = :companyId
              AND n.userId = :userId
              AND (:unreadOnly = false OR n.read = false)
            ORDER BY n.createdAt DESC
            """)
    Page<Notification> findForUser(
            @Param("companyId") UUID companyId,
            @Param("userId") UUID userId,
            @Param("unreadOnly") boolean unreadOnly,
            Pageable pageable
    );

    long countByCompanyIdAndUserIdAndReadFalse(UUID companyId, UUID userId);

    Optional<Notification> findByIdAndCompanyIdAndUserId(UUID id, UUID companyId, UUID userId);

    @Modifying
    @Query("""
            UPDATE Notification n
            SET n.read = true, n.readAt = :now
            WHERE n.companyId = :companyId AND n.userId = :userId AND n.read = false
            """)
    int markAllRead(@Param("companyId") UUID companyId, @Param("userId") UUID userId, @Param("now") Instant now);
}
