package com.signatory.contract;

import com.signatory.audit.AuditLogService;
import com.signatory.common.BusinessException;
import com.signatory.common.ForbiddenException;
import com.signatory.common.ResourceNotFoundException;
import com.signatory.notification.NotificationService;
import com.signatory.security.SecurityUtils;
import com.signatory.security.UserPrincipal;
import com.signatory.workspace.UserAccount;
import com.signatory.workspace.UserAccountRepository;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

@Service
public class ContractCommentService {

    private final ContractCommentRepository commentRepository;
    private final ContractRepository contractRepository;
    private final UserAccountRepository userRepository;
    private final NotificationService notificationService;
    private final AuditLogService auditLogService;

    public ContractCommentService(
            ContractCommentRepository commentRepository,
            ContractRepository contractRepository,
            UserAccountRepository userRepository,
            NotificationService notificationService,
            AuditLogService auditLogService
    ) {
        this.commentRepository = commentRepository;
        this.contractRepository = contractRepository;
        this.userRepository = userRepository;
        this.notificationService = notificationService;
        this.auditLogService = auditLogService;
    }

    @Transactional(readOnly = true)
    public List<CommentDto> list(UUID contractId) {
        UUID companyId = SecurityUtils.currentCompanyId();
        contractRepository.findByIdAndCompanyId(contractId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Contract not found."));

        List<ContractComment> comments = commentRepository
                .findByCompanyIdAndContractIdAndDeletedAtIsNullOrderByCreatedAtAsc(companyId, contractId);
        Map<UUID, String> userNames = new HashMap<>();
        for (UserAccount u : userRepository.findByCompanyIdAndStatusOrderByFullNameAsc(companyId, "ACTIVE")) {
            userNames.put(u.getId(), u.getFullName());
        }

        return comments.stream()
                .map(c -> new CommentDto(
                        c.getId(),
                        c.getContractId(),
                        c.getAuthorId(),
                        userNames.getOrDefault(c.getAuthorId(), "Workspace User"),
                        c.getParentId(),
                        c.getBody(),
                        c.getMentionedUserIds(),
                        c.getCreatedAt(),
                        c.getUpdatedAt()
                ))
                .toList();
    }

    @Transactional
    public CommentDto create(UUID contractId, CreateCommentRequest req) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "APPROVER", "EMPLOYEE");
        UserPrincipal current = SecurityUtils.currentUser();
        UUID companyId = current.companyId();

        Contract contract = contractRepository.findByIdAndCompanyId(contractId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Contract not found."));

        if (req.parentId() != null) {
            commentRepository.findByIdAndCompanyIdAndDeletedAtIsNull(req.parentId(), companyId)
                    .filter(parent -> parent.getContractId().equals(contractId))
                    .orElseThrow(() -> new BusinessException("Referenced parent comment does not belong to this contract."));
        }

        List<UserAccount> activeUsers = userRepository.findByCompanyIdAndStatusOrderByFullNameAsc(companyId, "ACTIVE");
        String lowerBody = req.body().toLowerCase();
        List<UUID> mentionedIds = new ArrayList<>();
        for (UserAccount u : activeUsers) {
            if (u.getId().equals(current.userId())) continue;
            if (lowerBody.contains("@" + u.getEmail().toLowerCase()) ||
                lowerBody.contains("@" + u.getFullName().toLowerCase().replace(" ", ""))) {
                mentionedIds.add(u.getId());
            }
        }

        ContractComment comment = new ContractComment();
        comment.setCompanyId(companyId);
        comment.setContractId(contractId);
        comment.setAuthorId(current.userId());
        comment.setParentId(req.parentId());
        comment.setBody(req.body().trim());
        comment.setMentionedUserIds(mentionedIds);
        comment = commentRepository.save(comment);

        for (UUID uid : mentionedIds) {
            notificationService.notifyUser(
                    companyId, uid, "CONTRACT",
                    "Mentioned on " + contract.getContractNumber(),
                    current.fullName() + " mentioned you in a comment on \"" + contract.getTitle() + "\".",
                    "CONTRACT", contract.getId()
            );
        }

        auditLogService.recordCurrent("CONTRACT_COMMENT_ADDED", "CONTRACT", contract.getId(),
                contract.getContractNumber(), Map.of("commentId", comment.getId().toString(), "mentions", mentionedIds.size()));

        return new CommentDto(
                comment.getId(), comment.getContractId(), comment.getAuthorId(), current.fullName(),
                comment.getParentId(), comment.getBody(), comment.getMentionedUserIds(),
                comment.getCreatedAt(), comment.getUpdatedAt()
        );
    }

    @Transactional
    public void delete(UUID contractId, UUID commentId) {
        UserPrincipal current = SecurityUtils.currentUser();
        ContractComment comment = commentRepository
                .findByIdAndCompanyIdAndDeletedAtIsNull(commentId, current.companyId())
                .filter(c -> c.getContractId().equals(contractId))
                .orElseThrow(() -> new ResourceNotFoundException("Comment not found."));

        boolean isPrivileged = SecurityUtils.hasAnyRole("ADMIN", "LEGAL_MANAGER");
        if (!isPrivileged && !comment.getAuthorId().equals(current.userId())) {
            throw new ForbiddenException("You can only delete your own comments.");
        }
        comment.setDeletedAt(Instant.now());
        commentRepository.save(comment);
        auditLogService.recordCurrent("CONTRACT_COMMENT_DELETED", "CONTRACT", contractId,
                commentId.toString(), Map.of());
    }

    public record CreateCommentRequest(
            @NotBlank @Size(max = 3000) String body,
            UUID parentId
    ) {}

    public record CommentDto(
            UUID id,
            UUID contractId,
            UUID authorId,
            String authorName,
            UUID parentId,
            String body,
            List<UUID> mentionedUserIds,
            Instant createdAt,
            Instant updatedAt
    ) {}
}
