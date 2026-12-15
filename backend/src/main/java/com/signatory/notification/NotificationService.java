package com.signatory.notification;

import com.signatory.common.PageResponse;
import com.signatory.common.ResourceNotFoundException;
import com.signatory.security.SecurityUtils;
import com.signatory.security.UserPrincipal;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
public class NotificationService {

    private final NotificationRepository notificationRepository;

    public NotificationService(NotificationRepository notificationRepository) {
        this.notificationRepository = notificationRepository;
    }

    @Transactional
    public void notifyUser(
            UUID companyId,
            UUID userId,
            String category,
            String title,
            String message,
            String entityType,
            UUID entityId
    ) {
        Notification notification = new Notification();
        notification.setCompanyId(companyId);
        notification.setUserId(userId);
        notification.setCategory(category);
        notification.setTitle(title);
        notification.setMessage(message);
        notification.setEntityType(entityType);
        notification.setEntityId(entityId);
        notificationRepository.save(notification);
    }

    @Transactional(readOnly = true)
    public NotificationFeedResponse listForCurrentUser(boolean unreadOnly, int page, int size) {
        UserPrincipal current = SecurityUtils.currentUser();
        int safeSize = Math.min(Math.max(size, 1), 50);
        var pageData = notificationRepository.findForUser(
                current.companyId(),
                current.userId(),
                unreadOnly,
                PageRequest.of(Math.max(page, 0), safeSize)
        ).map(NotificationResponse::from);
        long unreadCount = notificationRepository.countByCompanyIdAndUserIdAndReadFalse(
                current.companyId(), current.userId()
        );
        return new NotificationFeedResponse(unreadCount, PageResponse.from(pageData));
    }

    @Transactional(readOnly = true)
    public long unreadCount() {
        UserPrincipal current = SecurityUtils.currentUser();
        return notificationRepository.countByCompanyIdAndUserIdAndReadFalse(current.companyId(), current.userId());
    }

    @Transactional
    public void markRead(UUID id) {
        UserPrincipal current = SecurityUtils.currentUser();
        Notification n = notificationRepository.findByIdAndCompanyIdAndUserId(id, current.companyId(), current.userId())
                .orElseThrow(() -> new ResourceNotFoundException("Notification not found."));
        if (!n.isRead()) {
            n.setRead(true);
            n.setReadAt(Instant.now());
            notificationRepository.save(n);
        }
    }

    @Transactional
    public int markAllRead() {
        UserPrincipal current = SecurityUtils.currentUser();
        return notificationRepository.markAllRead(current.companyId(), current.userId(), Instant.now());
    }

    public record NotificationResponse(
            UUID id,
            String category,
            String title,
            String message,
            String entityType,
            UUID entityId,
            boolean read,
            Instant readAt,
            Instant createdAt
    ) {
        static NotificationResponse from(Notification n) {
            return new NotificationResponse(
                    n.getId(), n.getCategory(), n.getTitle(), n.getMessage(),
                    n.getEntityType(), n.getEntityId(), n.isRead(), n.getReadAt(), n.getCreatedAt()
            );
        }
    }

    public record NotificationFeedResponse(
            long unreadCount,
            PageResponse<NotificationResponse> notifications
    ) {}
}
