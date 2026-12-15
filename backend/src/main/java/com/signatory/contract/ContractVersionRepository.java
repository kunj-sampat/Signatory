package com.signatory.contract;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ContractVersionRepository extends JpaRepository<ContractVersion, UUID> {

    Optional<ContractVersion> findByIdAndCompanyId(UUID id, UUID companyId);

    Optional<ContractVersion> findByContractIdAndVersionNumberAndCompanyId(UUID contractId, int versionNumber, UUID companyId);

    @Query("""
            SELECT v.id AS id,
                   v.contractId AS contractId,
                   v.versionNumber AS versionNumber,
                   v.fileName AS fileName,
                   v.mimeType AS mimeType,
                   v.fileSizeBytes AS fileSizeBytes,
                   v.fileChecksumSha256 AS fileChecksumSha256,
                   v.changeSummary AS changeSummary,
                   v.uploadedBy AS uploadedBy,
                   u.fullName AS uploadedByName,
                   v.createdAt AS createdAt
            FROM ContractVersion v
            JOIN com.signatory.workspace.UserAccount u ON u.id = v.uploadedBy
            WHERE v.companyId = :companyId AND v.contractId = :contractId
            ORDER BY v.versionNumber DESC
            """)
    List<VersionSummaryProjection> findSummariesByContract(@Param("companyId") UUID companyId, @Param("contractId") UUID contractId);

    interface VersionSummaryProjection {
        UUID getId();
        UUID getContractId();
        int getVersionNumber();
        String getFileName();
        String getMimeType();
        long getFileSizeBytes();
        String getFileChecksumSha256();
        String getChangeSummary();
        UUID getUploadedBy();
        String getUploadedByName();
        java.time.Instant getCreatedAt();
    }
}
