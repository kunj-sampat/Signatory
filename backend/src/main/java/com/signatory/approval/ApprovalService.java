package com.signatory.approval;

import com.signatory.audit.AuditLogService;
import com.signatory.common.BusinessException;
import com.signatory.common.ForbiddenException;
import com.signatory.common.PageResponse;
import com.signatory.common.ResourceNotFoundException;
import com.signatory.common.WorkspaceCacheService;
import com.signatory.contract.Contract;
import com.signatory.contract.ContractRepository;
import com.signatory.email.EmailService;
import com.signatory.integration.AutomationWebhookService;
import com.signatory.notification.NotificationService;
import com.signatory.security.SecurityUtils;
import com.signatory.security.UserPrincipal;
import com.signatory.workspace.UserAccount;
import com.signatory.workspace.UserAccountRepository;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class ApprovalService {

    private final ContractApprovalRepository approvalRepository;
    private final ApprovalHistoryRepository historyRepository;
    private final ContractRepository contractRepository;
    private final UserAccountRepository userRepository;
    private final NotificationService notificationService;
    private final EmailService emailService;
    private final AuditLogService auditLogService;
    private final WorkspaceCacheService cacheService;
    private final AutomationWebhookService webhookService;

    public ApprovalService(
            ContractApprovalRepository approvalRepository,
            ApprovalHistoryRepository historyRepository,
            ContractRepository contractRepository,
            UserAccountRepository userRepository,
            NotificationService notificationService,
            EmailService emailService,
            AuditLogService auditLogService,
            WorkspaceCacheService cacheService,
            AutomationWebhookService webhookService
    ) {
        this.approvalRepository = approvalRepository;
        this.historyRepository = historyRepository;
        this.contractRepository = contractRepository;
        this.userRepository = userRepository;
        this.notificationService = notificationService;
        this.emailService = emailService;
        this.auditLogService = auditLogService;
        this.cacheService = cacheService;
        this.webhookService = webhookService;
    }

    @Transactional(readOnly = true)
    public PageResponse<ApprovalQueueItemDto> list(String status, boolean mineOnly, UUID contractId, String query, int page, int size) {
        UserPrincipal current = SecurityUtils.currentUser();
        UUID approverFilter = mineOnly ? current.userId() : null;
        int safeSize = Math.min(Math.max(size, 1), 100);
        var result = approvalRepository.searchQueue(
                current.companyId(),
                blankToNull(status),
                approverFilter,
                contractId,
                blankToNull(query),
                PageRequest.of(Math.max(page, 0), safeSize)
        ).map(ApprovalQueueItemDto::from);
        return PageResponse.from(result);
    }

    @Transactional(readOnly = true)
    public ContractApprovalDetailDto getForContract(UUID contractId) {
        UUID companyId = SecurityUtils.currentCompanyId();
        contractRepository.findByIdAndCompanyId(contractId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Contract not found."));

        var queue = approvalRepository.searchQueue(companyId, null, null, contractId, null, PageRequest.of(0, 50))
                .map(ApprovalQueueItemDto::from)
                .getContent();

        var history = historyRepository.findByContract(companyId, contractId)
                .stream()
                .map(ApprovalHistoryDto::from)
                .toList();

        return new ContractApprovalDetailDto(queue, history);
    }

    @Transactional
    public List<ApprovalQueueItemDto> assignApprovers(UUID contractId, AssignApproversRequest req) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "EMPLOYEE");
        UserPrincipal current = SecurityUtils.currentUser();
        UUID companyId = current.companyId();

        Contract contract = contractRepository.findByIdAndCompanyId(contractId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Contract not found."));

        if ("EMPLOYEE".equals(current.role()) && !contract.getOwnerId().equals(current.userId()) && !contract.getCreatedBy().equals(current.userId())) {
            throw new ForbiddenException("You can only request approvals for contracts you own or created.");
        }
        if ("ARCHIVED".equals(contract.getStatus())) {
            throw new BusinessException("Cannot assign approvers to an archived contract.");
        }

        List<ContractApproval> existingPending = approvalRepository
                .findByCompanyIdAndContractIdOrderBySequenceOrderAscCreatedAtAsc(companyId, contractId)
                .stream()
                .filter(a -> "PENDING".equals(a.getStatus()))
                .toList();

        for (ContractApproval old : existingPending) {
            old.setStatus("CANCELLED");
            approvalRepository.save(old);
            recordHistory(companyId, contractId, old.getId(), current.userId(), "CANCELLED", "Superseded by new approval assignment");
        }

        List<UUID> distinctApprovers = req.approverIds().stream().distinct().toList();
        List<ContractApproval> created = new ArrayList<>();
        int seq = 1;
        for (UUID approverId : distinctApprovers) {
            UserAccount approver = userRepository.findByIdAndCompanyId(approverId, companyId)
                    .orElseThrow(() -> new BusinessException("Approver does not belong to your workspace."));
            if (!"ACTIVE".equals(approver.getStatus())) {
                throw new BusinessException("Approver account is not active: " + approver.getFullName());
            }
            if (!List.of("ADMIN", "LEGAL_MANAGER", "APPROVER").contains(approver.getRole())) {
                throw new BusinessException(approver.getFullName() + " does not have an approval-eligible role.");
            }

            int safeSlaHours = req.slaHours() != null ? Math.min(Math.max(req.slaHours(), 1), 2160) : 72;
            ContractApproval approval = new ContractApproval();
            approval.setCompanyId(companyId);
            approval.setContractId(contractId);
            approval.setVersionId(contract.getCurrentVersionId());
            approval.setApproverId(approverId);
            approval.setAssignedBy(current.userId());
            approval.setSequenceOrder(seq++);
            approval.setStatus("PENDING");
            approval.setSlaHours(safeSlaHours);
            approval.setDueDate(req.dueDate() != null ? req.dueDate() : LocalDate.now().plusDays(Math.max(1, (int) Math.ceil(safeSlaHours / 24.0))));
            approval.setNotifiedAt(Instant.now());
            approvalRepository.save(approval);
            created.add(approval);

            recordHistory(companyId, contractId, approval.getId(), current.userId(), "ASSIGNED",
                    "Assigned to " + approver.getFullName() + (req.note() != null && !req.note().isBlank() ? ": " + req.note().trim() : ""));

            notificationService.notifyUser(
                    companyId,
                    approver.getId(),
                    "APPROVAL",
                    "Approval requested: " + contract.getContractNumber(),
                    current.fullName() + " assigned you to review and approve \"" + contract.getTitle() + "\".",
                    "CONTRACT",
                    contract.getId()
            );

            emailService.sendApprovalNotification(
                    approver.getEmail(),
                    approver.getFullName(),
                    contract.getContractNumber(),
                    contract.getTitle(),
                    "Your approval is requested",
                    current.fullName() + " assigned you to approve this agreement" +
                            (approval.getDueDate() != null ? " by " + approval.getDueDate() + "." : ".")
            );
        }

        contract.setStatus("PENDING_APPROVAL");
        contractRepository.save(contract);

        auditLogService.recordCurrent("APPROVALS_ASSIGNED", "CONTRACT", contract.getId(),
                contract.getContractNumber() + " — " + contract.getTitle(),
                Map.of("approverCount", created.size()));
        cacheService.evictCompany(companyId);

        return getForContract(contractId).approvals();
    }

    @Transactional
    public ApprovalQueueItemDto decide(UUID approvalId, ApprovalDecisionRequest req) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "APPROVER");
        UserPrincipal current = SecurityUtils.currentUser();
        UUID companyId = current.companyId();

        ContractApproval approval = approvalRepository.findByIdAndCompanyId(approvalId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Approval task not found."));

        if (!"PENDING".equals(approval.getStatus())) {
            throw new BusinessException("This approval request has already been finalized.");
        }
        if ("APPROVER".equals(current.role()) && !approval.getApproverId().equals(current.userId())) {
            throw new ForbiddenException("You can only act on approvals assigned to you.");
        }

        String decision = req.decision().toUpperCase();
        if (!"APPROVED".equals(decision) && !"REJECTED".equals(decision)) {
            throw new BusinessException("Decision must be APPROVED or REJECTED.");
        }
        if ("REJECTED".equals(decision) && (req.comment() == null || req.comment().isBlank())) {
            throw new BusinessException("Please include a comment explaining the rejection reason.");
        }

        Contract contract = contractRepository.findByIdAndCompanyId(approval.getContractId(), companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Contract not found."));

        approval.setStatus(decision);
        approval.setDecisionComment(blankToNull(req.comment()));
        approval.setDecidedAt(Instant.now());
        approvalRepository.save(approval);

        recordHistory(companyId, contract.getId(), approval.getId(), current.userId(), decision, blankToNull(req.comment()));

        UserAccount owner = userRepository.findByIdAndCompanyId(contract.getOwnerId(), companyId).orElse(null);

        if ("REJECTED".equals(decision)) {
            // Cancel remaining pending steps and return contract to DRAFT for revision
            approvalRepository.findByCompanyIdAndContractIdOrderBySequenceOrderAscCreatedAtAsc(companyId, contract.getId())
                    .stream()
                    .filter(other -> "PENDING".equals(other.getStatus()))
                    .forEach(other -> {
                        other.setStatus("CANCELLED");
                        approvalRepository.save(other);
                    });
            contract.setStatus("DRAFT");
            contractRepository.save(contract);

            if (owner != null) {
                notificationService.notifyUser(
                        companyId, owner.getId(), "APPROVAL",
                        "Contract rejected: " + contract.getContractNumber(),
                        current.fullName() + " rejected \"" + contract.getTitle() + "\": " + req.comment().trim(),
                        "CONTRACT", contract.getId()
                );
                emailService.sendApprovalNotification(
                        owner.getEmail(), owner.getFullName(),
                        contract.getContractNumber(), contract.getTitle(),
                        "Contract approval rejected",
                        current.fullName() + " rejected the contract with comment: \"" + req.comment().trim() + "\""
                );
            }
        } else {
            long remaining = approvalRepository.countByCompanyIdAndContractIdAndStatus(companyId, contract.getId(), "PENDING");
            if (remaining == 0) {
                contract.setStatus("ACTIVE");
                if (contract.getSignedDate() == null) {
                    contract.setSignedDate(LocalDate.now());
                }
                contractRepository.save(contract);

                if (owner != null) {
                    notificationService.notifyUser(
                            companyId, owner.getId(), "APPROVAL",
                            "Contract approved: " + contract.getContractNumber(),
                            "All required approvers have approved \"" + contract.getTitle() + "\". Status is now Active.",
                            "CONTRACT", contract.getId()
                    );
                    emailService.sendApprovalNotification(
                            owner.getEmail(), owner.getFullName(),
                            contract.getContractNumber(), contract.getTitle(),
                            "Contract fully approved",
                            "All assigned approvers have approved this agreement. It is now Active in Signatory."
                    );
                }
                webhookService.emitEvent(companyId, "contract.approved", Map.of(
                        "contractId", contract.getId().toString(),
                        "contractNumber", contract.getContractNumber(),
                        "title", contract.getTitle(),
                        "approvedBy", current.fullName()
                ));
            } else if (owner != null && !owner.getId().equals(current.userId())) {
                notificationService.notifyUser(
                        companyId, owner.getId(), "APPROVAL",
                        "Approval step completed: " + contract.getContractNumber(),
                        current.fullName() + " approved \"" + contract.getTitle() + "\". " + remaining + " approval(s) remaining.",
                        "CONTRACT", contract.getId()
                );
            }
        }

        auditLogService.recordCurrent("APPROVAL_" + decision, "CONTRACT", contract.getId(),
                contract.getContractNumber() + " — " + contract.getTitle(),
                Map.of("approvalId", approval.getId().toString(), "comment", req.comment() != null ? req.comment() : ""));
        cacheService.evictCompany(companyId);

        return approvalRepository.findProjectionById(companyId, approval.getId())
                .map(ApprovalQueueItemDto::from)
                .orElseThrow();
    }

    @Transactional
    public ApprovalQueueItemDto delegate(UUID approvalId, DelegateApprovalRequest req) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "APPROVER");
        UserPrincipal current = SecurityUtils.currentUser();
        UUID companyId = current.companyId();

        ContractApproval approval = approvalRepository.findByIdAndCompanyId(approvalId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Approval task not found."));
        if (!"PENDING".equals(approval.getStatus())) {
            throw new BusinessException("Only pending approvals can be delegated.");
        }
        if ("APPROVER".equals(current.role()) && !approval.getApproverId().equals(current.userId())) {
            throw new ForbiddenException("You can only delegate approvals assigned to you.");
        }
        if (req.newApproverId().equals(approval.getApproverId())) {
            throw new BusinessException("Select a different workspace member to delegate to.");
        }

        UserAccount delegate = userRepository.findByIdAndCompanyId(req.newApproverId(), companyId)
                .orElseThrow(() -> new BusinessException("Target approver does not belong to this workspace."));
        if (!"ACTIVE".equals(delegate.getStatus()) || !List.of("ADMIN", "LEGAL_MANAGER", "APPROVER").contains(delegate.getRole())) {
            throw new BusinessException("Target member is not an active approval-eligible user.");
        }

        Contract contract = contractRepository.findByIdAndCompanyId(approval.getContractId(), companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Contract not found."));

        UUID previousApproverId = approval.getApproverId();
        approval.setDelegatedFrom(previousApproverId);
        approval.setDelegatedReason(blankToNull(req.reason()));
        approval.setApproverId(delegate.getId());
        approval.setNotifiedAt(Instant.now());
        approvalRepository.save(approval);

        String note = "Delegated from previous approver to " + delegate.getFullName() +
                (req.reason() != null && !req.reason().isBlank() ? ": " + req.reason().trim() : "");
        recordHistory(companyId, contract.getId(), approval.getId(), current.userId(), "DELEGATED", note);

        notificationService.notifyUser(
                companyId, delegate.getId(), "APPROVAL",
                "Approval delegated: " + contract.getContractNumber(),
                current.fullName() + " delegated approval of \"" + contract.getTitle() + "\" to you.",
                "CONTRACT", contract.getId()
        );
        emailService.sendApprovalNotification(
                delegate.getEmail(), delegate.getFullName(),
                contract.getContractNumber(), contract.getTitle(),
                "Approval delegated to you",
                current.fullName() + " delegated approval responsibility for this agreement to you."
        );

        auditLogService.recordCurrent("APPROVAL_DELEGATED", "CONTRACT", contract.getId(),
                contract.getContractNumber() + " -> " + delegate.getFullName(),
                Map.of("approvalId", approval.getId().toString(), "newApproverId", delegate.getId().toString()));
        cacheService.evictCompany(companyId);

        return approvalRepository.findProjectionById(companyId, approval.getId())
                .map(ApprovalQueueItemDto::from)
                .orElseThrow();
    }

    @Transactional
    public List<ApprovalHistoryDto> addComment(UUID contractId, ApprovalCommentRequest req) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "APPROVER", "EMPLOYEE");
        UserPrincipal current = SecurityUtils.currentUser();
        UUID companyId = current.companyId();

        Contract contract = contractRepository.findByIdAndCompanyId(contractId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Contract not found."));

        recordHistory(companyId, contract.getId(), null, current.userId(), "COMMENTED", req.comment().trim());
        auditLogService.recordCurrent("APPROVAL_COMMENT_ADDED", "CONTRACT", contract.getId(),
                contract.getContractNumber(), Map.of());

        return historyRepository.findByContract(companyId, contractId)
                .stream()
                .map(ApprovalHistoryDto::from)
                .toList();
    }

    /** Manually triggers an SLA breach & escalation sweep inside the caller's tenant workspace. */
    @Transactional
    public SlaSweepResult runSlaCheckForCurrentCompany() {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER");
        UUID companyId = SecurityUtils.currentCompanyId();
        int escalated = sweepBreachedSlas(companyId);
        return new SlaSweepResult(escalated, Instant.now());
    }

    /** Idempotent SLA breach detector invoked both on demand and by the daily lifecycle scheduler. */
    @Transactional
    public int sweepBreachedSlas(UUID optionalCompanyId) {
        List<ContractApproval> pending = approvalRepository.findPendingUnescalatedForSlaSweep(optionalCompanyId);
        Instant now = Instant.now();
        LocalDate today = LocalDate.now();
        int escalatedCount = 0;

        for (ContractApproval approval : pending) {
            int slaHours = Math.max(1, approval.getSlaHours());
            Instant slaDeadline = approval.getCreatedAt().plus(slaHours, ChronoUnit.HOURS);
            boolean overdueDate = approval.getDueDate() != null && approval.getDueDate().isBefore(today);
            if (now.isBefore(slaDeadline) && !overdueDate) {
                continue;
            }

            Contract contract = contractRepository.findByIdAndCompanyId(approval.getContractId(), approval.getCompanyId()).orElse(null);
            if (contract == null || "ARCHIVED".equals(contract.getStatus())) {
                continue;
            }

            List<UserAccount> admins = userRepository.findByCompanyIdAndRoleAndStatus(approval.getCompanyId(), "ADMIN", "ACTIVE");
            if (admins.isEmpty()) {
                admins = userRepository.findByCompanyIdAndRoleAndStatus(approval.getCompanyId(), "LEGAL_MANAGER", "ACTIVE");
            }
            if (admins.isEmpty()) {
                continue;
            }

            UserAccount primaryTarget = admins.stream()
                    .filter(a -> !a.getId().equals(approval.getApproverId()))
                    .findFirst()
                    .orElse(admins.get(0));

            approval.setEscalatedAt(now);
            approval.setEscalatedTo(primaryTarget.getId());
            approvalRepository.save(approval);

            recordHistory(approval.getCompanyId(), contract.getId(), approval.getId(), primaryTarget.getId(),
                    "SLA_ESCALATED", "Approval exceeded " + slaHours + "h SLA; escalated to " + primaryTarget.getFullName());

            for (UserAccount target : admins) {
                notificationService.notifyUser(
                        approval.getCompanyId(), target.getId(), "APPROVAL",
                        "Approval SLA breached: " + contract.getContractNumber(),
                        "\"" + contract.getTitle() + "\" exceeded its " + slaHours + "h approval SLA and has been escalated.",
                        "CONTRACT", contract.getId()
                );
                emailService.sendApprovalNotification(
                        target.getEmail(), target.getFullName(),
                        contract.getContractNumber(), contract.getTitle(),
                        "Approval SLA escalated",
                        "A pending approval step exceeded its " + slaHours + "h SLA and requires review."
                );
            }

            auditLogService.record(approval.getCompanyId(), primaryTarget.getId(), primaryTarget.getEmail(), primaryTarget.getFullName(),
                    "APPROVAL_SLA_ESCALATED", "CONTRACT", contract.getId(),
                    contract.getContractNumber() + " — " + contract.getTitle(),
                    Map.of("approvalId", approval.getId().toString(), "slaHours", slaHours));
            cacheService.evictCompany(approval.getCompanyId());
            escalatedCount++;
        }
        return escalatedCount;
    }

    private void recordHistory(UUID companyId, UUID contractId, UUID approvalId, UUID actorId, String action, String comment) {
        ApprovalHistory history = new ApprovalHistory();
        history.setCompanyId(companyId);
        history.setContractId(contractId);
        history.setApprovalId(approvalId);
        history.setActorId(actorId);
        history.setAction(action);
        history.setComment(comment);
        historyRepository.save(history);
    }

    private String blankToNull(String val) {
        return (val == null || val.isBlank()) ? null : val.trim();
    }

    public record AssignApproversRequest(
            @NotEmpty List<UUID> approverIds,
            LocalDate dueDate,
            @jakarta.validation.constraints.Min(1) @jakarta.validation.constraints.Max(2160) Integer slaHours,
            @Size(max = 500) String note
    ) {}

    public record SlaSweepResult(int escalatedCount, Instant checkedAt) {}

    public record ApprovalDecisionRequest(
            @NotNull String decision,
            @Size(max = 2000) String comment
    ) {}

    public record DelegateApprovalRequest(
            @NotNull UUID newApproverId,
            @Size(max = 500) String reason
    ) {}

    public record ApprovalCommentRequest(
            @jakarta.validation.constraints.NotBlank @Size(max = 2000) String comment
    ) {}

    public record ApprovalQueueItemDto(
            UUID id,
            UUID contractId,
            String contractNumber,
            String contractTitle,
            String counterpartyName,
            BigDecimal contractValue,
            String currency,
            UUID approverId,
            String approverName,
            UUID assignedBy,
            String assignedByName,
            int sequenceOrder,
            String status,
            LocalDate dueDate,
            int slaHours,
            Instant slaDeadlineAt,
            String slaStatus,
            Instant escalatedAt,
            String decisionComment,
            Instant decidedAt,
            Instant createdAt
    ) {
        static ApprovalQueueItemDto from(ContractApprovalRepository.ApprovalQueueProjection p) {
            int sla = p.getSlaHours() > 0 ? p.getSlaHours() : 72;
            Instant deadline = p.getCreatedAt().plus(sla, ChronoUnit.HOURS);
            String slaStatus;
            if ("APPROVED".equals(p.getStatus()) || "REJECTED".equals(p.getStatus())) {
                slaStatus = (p.getDecidedAt() != null && !p.getDecidedAt().isAfter(deadline)) ? "MET" : "CLOSED_LATE";
            } else if ("CANCELLED".equals(p.getStatus())) {
                slaStatus = "CANCELLED";
            } else if (p.getEscalatedAt() != null) {
                slaStatus = "ESCALATED";
            } else {
                Instant now = Instant.now();
                boolean datePassed = p.getDueDate() != null && p.getDueDate().isBefore(LocalDate.now());
                if (now.isAfter(deadline) || datePassed) {
                    slaStatus = "BREACHED";
                } else if (ChronoUnit.HOURS.between(now, deadline) <= Math.max(4, sla / 4)) {
                    slaStatus = "AT_RISK";
                } else {
                    slaStatus = "ON_TIME";
                }
            }
            return new ApprovalQueueItemDto(
                    p.getId(), p.getContractId(), p.getContractNumber(), p.getContractTitle(),
                    p.getCounterpartyName(), p.getContractValue(), p.getCurrency(),
                    p.getApproverId(), p.getApproverName(), p.getAssignedBy(), p.getAssignedByName(),
                    p.getSequenceOrder(), p.getStatus(), p.getDueDate(), sla, deadline, slaStatus,
                    p.getEscalatedAt(), p.getDecisionComment(), p.getDecidedAt(), p.getCreatedAt()
            );
        }
    }

    public record ApprovalHistoryDto(
            UUID id,
            UUID contractId,
            UUID approvalId,
            UUID actorId,
            String actorName,
            String action,
            String comment,
            Instant createdAt
    ) {
        static ApprovalHistoryDto from(ApprovalHistoryRepository.ApprovalHistoryProjection p) {
            return new ApprovalHistoryDto(
                    p.getId(), p.getContractId(), p.getApprovalId(), p.getActorId(),
                    p.getActorName(), p.getAction(), p.getComment(), p.getCreatedAt()
            );
        }
    }

    public record ContractApprovalDetailDto(
            List<ApprovalQueueItemDto> approvals,
            List<ApprovalHistoryDto> history
    ) {}
}
