package com.signatory.obligation;

import com.signatory.audit.AuditLogService;
import com.signatory.common.BusinessException;
import com.signatory.common.ForbiddenException;
import com.signatory.common.PageResponse;
import com.signatory.common.ResourceNotFoundException;
import com.signatory.common.WorkspaceCacheService;
import com.signatory.contract.Contract;
import com.signatory.contract.ContractRepository;
import com.signatory.notification.NotificationService;
import com.signatory.security.SecurityUtils;
import com.signatory.security.UserPrincipal;
import com.signatory.storage.FileStorageService;
import com.signatory.workspace.UserAccountRepository;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class ObligationService {

    private static final Set<String> TYPES = Set.of("PAYMENT", "DELIVERABLE", "COMPLIANCE", "REPORTING", "SLA", "OTHER");
    private static final Set<String> PRIORITIES = Set.of("LOW", "MEDIUM", "HIGH", "CRITICAL");
    private static final Set<String> STATUSES = Set.of("OPEN", "IN_PROGRESS", "COMPLETED", "OVERDUE", "WAIVED");

    private final ObligationRepository obligationRepository;
    private final ContractRepository contractRepository;
    private final UserAccountRepository userRepository;
    private final NotificationService notificationService;
    private final AuditLogService auditLogService;
    private final WorkspaceCacheService cacheService;
    private final FileStorageService storageService;

    public ObligationService(
            ObligationRepository obligationRepository,
            ContractRepository contractRepository,
            UserAccountRepository userRepository,
            NotificationService notificationService,
            AuditLogService auditLogService,
            WorkspaceCacheService cacheService,
            FileStorageService storageService
    ) {
        this.obligationRepository = obligationRepository;
        this.contractRepository = contractRepository;
        this.userRepository = userRepository;
        this.notificationService = notificationService;
        this.auditLogService = auditLogService;
        this.cacheService = cacheService;
        this.storageService = storageService;
    }

    @Transactional(readOnly = true)
    public ObligationBundleDto list(
            UUID contractId,
            boolean mineOnly,
            String status,
            String priority,
            String query,
            int page,
            int size
    ) {
        UserPrincipal current = SecurityUtils.currentUser();
        UUID companyId = current.companyId();
        UUID assignee = mineOnly ? current.userId() : null;
        int safeSize = Math.min(Math.max(size, 1), 100);

        var pageData = obligationRepository.search(
                companyId, contractId, assignee, blankToNull(status), blankToNull(priority), blankToNull(query),
                PageRequest.of(Math.max(page, 0), safeSize)
        ).map(ObligationDto::from);

        var stats = obligationRepository.getStats(companyId);
        return new ObligationBundleDto(
                new ObligationStatsDto(
                        stats.getTotalCount(), stats.getCompletedCount(),
                        stats.getOnTrackCount(), stats.getOverdueCount(), stats.getDueThisWeekCount()
                ),
                PageResponse.from(pageData)
        );
    }

    @Transactional
    public ObligationDto create(CreateObligationRequest req) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "EMPLOYEE");
        UserPrincipal current = SecurityUtils.currentUser();
        UUID companyId = current.companyId();

        validateEnums(req.obligationType(), req.priority(), null);

        Contract contract = contractRepository.findByIdAndCompanyId(req.contractId(), companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Contract not found."));

        UUID assigneeId = req.assignedTo() != null ? req.assignedTo() : current.userId();
        userRepository.findByIdAndCompanyId(assigneeId, companyId)
                .orElseThrow(() -> new BusinessException("Assignee does not belong to your workspace."));

        Obligation ob = new Obligation();
        ob.setCompanyId(companyId);
        ob.setContractId(contract.getId());
        ob.setTitle(req.title().trim());
        ob.setDescription(blankToNull(req.description()));
        ob.setObligationType(req.obligationType() != null ? req.obligationType() : "DELIVERABLE");
        ob.setPriority(req.priority() != null ? req.priority() : "MEDIUM");
        ob.setAssignedTo(assigneeId);
        ob.setDueDate(req.dueDate());
        ob.setStatus(req.dueDate().isBefore(LocalDate.now()) ? "OVERDUE" : "OPEN");
        ob.setProgressPercent((short) 0);
        ob.setCreatedBy(current.userId());
        obligationRepository.save(ob);

        if (!assigneeId.equals(current.userId())) {
            notificationService.notifyUser(
                    companyId, assigneeId, "OBLIGATION",
                    "New obligation assigned: " + ob.getTitle(),
                    "Due " + ob.getDueDate() + " for contract " + contract.getContractNumber(),
                    "CONTRACT", contract.getId()
            );
        }

        auditLogService.recordCurrent("OBLIGATION_CREATED", "OBLIGATION", ob.getId(), ob.getTitle(),
                Map.of("contractNumber", contract.getContractNumber(), "dueDate", ob.getDueDate().toString()));
        cacheService.evictCompany(companyId);

        return fetchOneDto(companyId, ob.getId());
    }

    @Transactional
    public ObligationDto update(UUID id, UpdateObligationRequest req) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "APPROVER", "EMPLOYEE");
        UserPrincipal current = SecurityUtils.currentUser();
        UUID companyId = current.companyId();

        Obligation ob = obligationRepository.findByIdAndCompanyId(id, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Obligation not found."));

        boolean isPrivileged = SecurityUtils.hasAnyRole("ADMIN", "LEGAL_MANAGER");
        if (!isPrivileged && !ob.getAssignedTo().equals(current.userId()) && !ob.getCreatedBy().equals(current.userId())) {
            throw new ForbiddenException("You can only update obligations assigned to or created by you.");
        }

        validateEnums(req.obligationType(), req.priority(), req.status());

        if (req.title() != null && !req.title().isBlank()) {
            ob.setTitle(req.title().trim());
        }
        if (req.description() != null) {
            ob.setDescription(blankToNull(req.description()));
        }
        if (req.obligationType() != null) {
            ob.setObligationType(req.obligationType());
        }
        if (req.priority() != null) {
            ob.setPriority(req.priority());
        }
        if (req.dueDate() != null) {
            ob.setDueDate(req.dueDate());
        }
        if (req.assignedTo() != null) {
            userRepository.findByIdAndCompanyId(req.assignedTo(), companyId)
                    .orElseThrow(() -> new BusinessException("Assignee does not belong to your workspace."));
            ob.setAssignedTo(req.assignedTo());
        }

        if (req.progressPercent() != null) {
            ob.setProgressPercent(req.progressPercent().shortValue());
        }

        if (req.status() != null) {
            ob.setStatus(req.status());
            if ("COMPLETED".equals(req.status())) {
                ob.setProgressPercent((short) 100);
                ob.setCompletedAt(Instant.now());
                ob.setCompletedBy(current.userId());
            } else {
                ob.setCompletedAt(null);
                ob.setCompletedBy(null);
                if (("OPEN".equals(req.status()) || "IN_PROGRESS".equals(req.status()))
                        && ob.getDueDate().isBefore(LocalDate.now())) {
                    ob.setStatus("OVERDUE");
                }
            }
        } else if (req.progressPercent() != null) {
            if (req.progressPercent() == 100) {
                ob.setStatus("COMPLETED");
                ob.setCompletedAt(Instant.now());
                ob.setCompletedBy(current.userId());
            } else if (req.progressPercent() > 0 && "OPEN".equals(ob.getStatus())) {
                ob.setStatus("IN_PROGRESS");
            }
        }

        obligationRepository.save(ob);

        auditLogService.recordCurrent("OBLIGATION_UPDATED", "OBLIGATION", ob.getId(), ob.getTitle(),
                Map.of("status", ob.getStatus(), "progress", ob.getProgressPercent()));
        cacheService.evictCompany(companyId);

        return fetchOneDto(companyId, ob.getId());
    }

    /** Attaches proof/completion evidence to an obligation inside the caller's tenant workspace. */
    @Transactional
    public ObligationDto uploadEvidence(UUID id, MultipartFile file) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "APPROVER", "EMPLOYEE");
        UserPrincipal current = SecurityUtils.currentUser();
        UUID companyId = current.companyId();

        Obligation ob = obligationRepository.findByIdAndCompanyId(id, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Obligation not found."));

        if ("EMPLOYEE".equals(current.role()) && !ob.getAssignedTo().equals(current.userId()) && !ob.getCreatedBy().equals(current.userId())) {
            throw new ForbiddenException("Employees can only upload evidence for obligations assigned to or created by them.");
        }

        FileStorageService.StoredFileResult stored = storageService.storeEvidenceDocument(companyId, ob.getId(), file);
        ob.setEvidenceFileName(stored.fileName());
        ob.setEvidenceFilePath(stored.storedRelativePath());
        ob.setEvidenceMimeType(stored.mimeType());
        ob.setEvidenceFileSizeBytes(stored.fileSizeBytes());
        ob.setEvidenceSha256(stored.sha256());
        ob.setEvidenceUploadedBy(current.userId());
        ob.setEvidenceUploadedAt(Instant.now());
        obligationRepository.save(ob);

        auditLogService.recordCurrent("OBLIGATION_EVIDENCE_UPLOADED", "OBLIGATION", ob.getId(), ob.getTitle(),
                Map.of("fileName", stored.fileName(), "sha256", stored.sha256()));
        cacheService.evictCompany(companyId);
        return fetchOneDto(companyId, ob.getId());
    }

    /** Streams uploaded obligation proof/evidence after verifying workspace ownership. */
    @Transactional(readOnly = true)
    public EvidenceDownloadPayload downloadEvidence(UUID id) {
        UUID companyId = SecurityUtils.currentCompanyId();
        Obligation ob = obligationRepository.findByIdAndCompanyId(id, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Obligation not found."));
        if (ob.getEvidenceFilePath() == null || ob.getEvidenceFilePath().isBlank()) {
            throw new ResourceNotFoundException("No evidence file uploaded for this obligation.");
        }
        Resource resource = storageService.loadAsResource(ob.getEvidenceFilePath());
        auditLogService.recordCurrent("OBLIGATION_EVIDENCE_DOWNLOADED", "OBLIGATION", ob.getId(), ob.getTitle(),
                Map.of("fileName", ob.getEvidenceFileName() != null ? ob.getEvidenceFileName() : "evidence"));
        String mime = ob.getEvidenceMimeType() != null ? ob.getEvidenceMimeType() : "application/octet-stream";
        String name = ob.getEvidenceFileName() != null ? ob.getEvidenceFileName() : "obligation-evidence";
        return new EvidenceDownloadPayload(name, mime, resource);
    }

    public record EvidenceDownloadPayload(String fileName, String mimeType, Resource resource) {}

    private ObligationDto fetchOneDto(UUID companyId, UUID id) {
        return obligationRepository.findProjectionById(companyId, id)
                .map(ObligationDto::from)
                .orElseThrow(() -> new ResourceNotFoundException("Obligation not found."));
    }

    private void validateEnums(String type, String priority, String status) {
        if (type != null && !TYPES.contains(type)) throw new BusinessException("Invalid obligation type.");
        if (priority != null && !PRIORITIES.contains(priority)) throw new BusinessException("Invalid obligation priority.");
        if (status != null && !STATUSES.contains(status)) throw new BusinessException("Invalid obligation status.");
    }

    private String blankToNull(String val) {
        return (val == null || val.isBlank()) ? null : val.trim();
    }

    public record CreateObligationRequest(
            @NotNull UUID contractId,
            @NotBlank @Size(max = 255) String title,
            @Size(max = 2000) String description,
            String obligationType,
            String priority,
            UUID assignedTo,
            @NotNull LocalDate dueDate
    ) {}

    public record UpdateObligationRequest(
            @Size(max = 255) String title,
            @Size(max = 2000) String description,
            String obligationType,
            String priority,
            String status,
            UUID assignedTo,
            LocalDate dueDate,
            @Min(0) @Max(100) Integer progressPercent
    ) {}

    public record ObligationStatsDto(
            long totalCount,
            long completedCount,
            long onTrackCount,
            long overdueCount,
            long dueThisWeekCount
    ) {}

    public record ObligationDto(
            UUID id,
            UUID contractId,
            String contractNumber,
            String contractTitle,
            String counterpartyName,
            String title,
            String description,
            String obligationType,
            UUID assignedTo,
            String assignedToName,
            LocalDate dueDate,
            String status,
            String priority,
            short progressPercent,
            Instant completedAt,
            String evidenceFileName,
            String evidenceMimeType,
            Long evidenceFileSizeBytes,
            Instant evidenceUploadedAt,
            Instant updatedAt
    ) {
        static ObligationDto from(ObligationRepository.ObligationProjection p) {
            return new ObligationDto(
                    p.getId(), p.getContractId(), p.getContractNumber(), p.getContractTitle(),
                    p.getCounterpartyName(), p.getTitle(), p.getDescription(), p.getObligationType(),
                    p.getAssignedTo(), p.getAssignedToName(), p.getDueDate(), p.getStatus(),
                    p.getPriority(), p.getProgressPercent(), p.getCompletedAt(),
                    p.getEvidenceFileName(), p.getEvidenceMimeType(), p.getEvidenceFileSizeBytes(),
                    p.getEvidenceUploadedAt(), p.getUpdatedAt()
            );
        }
    }

    public record ObligationBundleDto(ObligationStatsDto stats, PageResponse<ObligationDto> obligations) {}
}
