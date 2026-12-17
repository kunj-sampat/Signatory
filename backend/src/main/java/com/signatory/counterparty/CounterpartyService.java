package com.signatory.counterparty;

import com.signatory.audit.AuditLogService;
import com.signatory.common.BusinessException;
import com.signatory.common.PageResponse;
import com.signatory.common.ResourceNotFoundException;
import com.signatory.common.WorkspaceCacheService;
import com.signatory.security.SecurityUtils;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class CounterpartyService {

    private static final Set<String> TYPES = Set.of("CLIENT", "SUPPLIER", "VENDOR", "PARTNER");
    private static final Set<String> RISKS = Set.of("LOW", "MEDIUM", "HIGH");
    private static final Set<String> STATUSES = Set.of("ACTIVE", "INACTIVE");

    private final CounterpartyRepository counterpartyRepository;
    private final AuditLogService auditLogService;
    private final WorkspaceCacheService cacheService;

    public CounterpartyService(
            CounterpartyRepository counterpartyRepository,
            AuditLogService auditLogService,
            WorkspaceCacheService cacheService
    ) {
        this.counterpartyRepository = counterpartyRepository;
        this.auditLogService = auditLogService;
        this.cacheService = cacheService;
    }

    @Transactional(readOnly = true)
    public PageResponse<CounterpartySummaryDto> list(String type, String status, String riskRating, String query, int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        var result = counterpartyRepository.searchWithStats(
                SecurityUtils.currentCompanyId(),
                blankToNull(type),
                blankToNull(status),
                blankToNull(riskRating),
                blankToNull(query),
                PageRequest.of(Math.max(page, 0), safeSize)
        ).map(p -> new CounterpartySummaryDto(
                p.getId(), p.getName(), p.getType(), p.getPrimaryContactName(),
                p.getPrimaryContactEmail(), p.getCountry(), p.getRiskRating(),
                p.getStatus(), p.getContractCount(), p.getTotalValue(), p.getUpdatedAt()
        ));
        return PageResponse.from(result);
    }

    @Transactional(readOnly = true)
    public List<CounterpartyOptionDto> options() {
        UUID companyId = SecurityUtils.currentCompanyId();
        return cacheService.getOrCompute(companyId, "counterpartyOptions", 60_000L, () ->
                counterpartyRepository.findByCompanyIdAndStatusOrderByNameAsc(companyId, "ACTIVE")
                        .stream()
                        .map(c -> new CounterpartyOptionDto(c.getId(), c.getName(), c.getType()))
                        .toList()
        );
    }

    @Transactional(readOnly = true)
    public CounterpartyDetailDto get(UUID id) {
        Counterparty cp = counterpartyRepository.findByIdAndCompanyId(id, SecurityUtils.currentCompanyId())
                .orElseThrow(() -> new ResourceNotFoundException("Counterparty not found."));
        return CounterpartyDetailDto.from(cp);
    }

    @Transactional
    public CounterpartyDetailDto create(CounterpartyUpsertRequest req) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "EMPLOYEE");
        validateEnums(req);
        UUID companyId = SecurityUtils.currentCompanyId();
        String trimmedName = req.name().trim();

        if (counterpartyRepository.existsByCompanyIdAndNameIgnoreCase(companyId, trimmedName)) {
            throw new BusinessException("A counterparty with this name already exists in your workspace.", HttpStatus.CONFLICT);
        }

        Counterparty cp = new Counterparty();
        cp.setCompanyId(companyId);
        cp.setCreatedBy(SecurityUtils.currentUserId());
        applyFields(cp, req, trimmedName);
        counterpartyRepository.save(cp);

        auditLogService.recordCurrent("COUNTERPARTY_CREATED", "COUNTERPARTY", cp.getId(), cp.getName(),
                Map.of("type", cp.getType(), "riskRating", cp.getRiskRating()));
        cacheService.evictCompany(companyId);

        return CounterpartyDetailDto.from(cp);
    }

    @Transactional
    public CounterpartyDetailDto update(UUID id, CounterpartyUpsertRequest req) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "EMPLOYEE");
        validateEnums(req);
        UUID companyId = SecurityUtils.currentCompanyId();
        Counterparty cp = counterpartyRepository.findByIdAndCompanyId(id, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Counterparty not found."));

        String trimmedName = req.name().trim();
        if (!cp.getName().equalsIgnoreCase(trimmedName)
                && counterpartyRepository.existsByCompanyIdAndNameIgnoreCase(companyId, trimmedName)) {
            throw new BusinessException("Another counterparty with this name already exists.", HttpStatus.CONFLICT);
        }

        applyFields(cp, req, trimmedName);
        counterpartyRepository.save(cp);

        auditLogService.recordCurrent("COUNTERPARTY_UPDATED", "COUNTERPARTY", cp.getId(), cp.getName(),
                Map.of("type", cp.getType(), "status", cp.getStatus()));
        cacheService.evictCompany(companyId);

        return CounterpartyDetailDto.from(cp);
    }

    private void validateEnums(CounterpartyUpsertRequest req) {
        if (!TYPES.contains(req.type())) {
            throw new BusinessException("Invalid counterparty type.");
        }
        if (req.riskRating() != null && !RISKS.contains(req.riskRating())) {
            throw new BusinessException("Invalid risk rating.");
        }
        if (req.status() != null && !STATUSES.contains(req.status())) {
            throw new BusinessException("Invalid status.");
        }
    }

    private void applyFields(Counterparty cp, CounterpartyUpsertRequest req, String trimmedName) {
        cp.setName(trimmedName);
        cp.setType(req.type());
        cp.setRegistrationNumber(blankToNull(req.registrationNumber()));
        cp.setTaxId(blankToNull(req.taxId()));
        cp.setPrimaryContactName(blankToNull(req.primaryContactName()));
        cp.setPrimaryContactEmail(blankToNull(req.primaryContactEmail()));
        cp.setPrimaryContactPhone(blankToNull(req.primaryContactPhone()));
        cp.setAddress(blankToNull(req.address()));
        cp.setCountry(blankToNull(req.country()));
        cp.setWebsite(blankToNull(req.website()));
        cp.setRiskRating(req.riskRating() != null ? req.riskRating() : "LOW");
        cp.setStatus(req.status() != null ? req.status() : "ACTIVE");
        cp.setNotes(blankToNull(req.notes()));
    }

    private String blankToNull(String val) {
        return (val == null || val.isBlank()) ? null : val.trim();
    }

    public record CounterpartyOptionDto(UUID id, String name, String type) {}

    public record CounterpartySummaryDto(
            UUID id,
            String name,
            String type,
            String primaryContactName,
            String primaryContactEmail,
            String country,
            String riskRating,
            String status,
            long contractCount,
            BigDecimal totalValue,
            Instant updatedAt
    ) {}

    public record CounterpartyDetailDto(
            UUID id,
            String name,
            String type,
            String registrationNumber,
            String taxId,
            String primaryContactName,
            String primaryContactEmail,
            String primaryContactPhone,
            String address,
            String country,
            String website,
            String riskRating,
            String status,
            String notes,
            Instant createdAt,
            Instant updatedAt
    ) {
        static CounterpartyDetailDto from(Counterparty cp) {
            return new CounterpartyDetailDto(
                    cp.getId(), cp.getName(), cp.getType(), cp.getRegistrationNumber(),
                    cp.getTaxId(), cp.getPrimaryContactName(), cp.getPrimaryContactEmail(),
                    cp.getPrimaryContactPhone(), cp.getAddress(), cp.getCountry(), cp.getWebsite(),
                    cp.getRiskRating(), cp.getStatus(), cp.getNotes(), cp.getCreatedAt(), cp.getUpdatedAt()
            );
        }
    }

    public record CounterpartyUpsertRequest(
            @NotBlank @Size(max = 200) String name,
            @NotBlank String type,
            @Size(max = 100) String registrationNumber,
            @Size(max = 100) String taxId,
            @Size(max = 150) String primaryContactName,
            @Email @Size(max = 255) String primaryContactEmail,
            @Size(max = 50) String primaryContactPhone,
            @Size(max = 1000) String address,
            @Size(max = 100) String country,
            @Size(max = 255) String website,
            String riskRating,
            String status,
            @Size(max = 2000) String notes
    ) {}
}
