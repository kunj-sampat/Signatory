package com.signatory.contract;

import com.github.difflib.DiffUtils;
import com.github.difflib.patch.AbstractDelta;
import com.github.difflib.patch.DeltaType;
import com.github.difflib.patch.Patch;
import com.signatory.audit.AuditLogService;
import com.signatory.common.BusinessException;
import com.signatory.common.ResourceNotFoundException;
import com.signatory.security.SecurityUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
public class ContractComparisonService {

    private final ContractRepository contractRepository;
    private final ContractVersionRepository versionRepository;
    private final AuditLogService auditLogService;

    public ContractComparisonService(
            ContractRepository contractRepository,
            ContractVersionRepository versionRepository,
            AuditLogService auditLogService
    ) {
        this.contractRepository = contractRepository;
        this.versionRepository = versionRepository;
        this.auditLogService = auditLogService;
    }

    @Transactional(readOnly = true)
    public ComparisonResult compare(UUID leftVersionId, UUID rightVersionId, UUID leftContractId, UUID rightContractId) {
        UUID companyId = SecurityUtils.currentCompanyId();

        ContractVersion leftVer;
        ContractVersion rightVer;

        if (leftVersionId != null && rightVersionId != null) {
            leftVer = versionRepository.findByIdAndCompanyId(leftVersionId, companyId)
                    .orElseThrow(() -> new ResourceNotFoundException("Left contract version not found."));
            rightVer = versionRepository.findByIdAndCompanyId(rightVersionId, companyId)
                    .orElseThrow(() -> new ResourceNotFoundException("Right contract version not found."));
        } else if (leftContractId != null && rightContractId != null) {
            Contract leftC = contractRepository.findByIdAndCompanyId(leftContractId, companyId)
                    .orElseThrow(() -> new ResourceNotFoundException("Left contract not found."));
            Contract rightC = contractRepository.findByIdAndCompanyId(rightContractId, companyId)
                    .orElseThrow(() -> new ResourceNotFoundException("Right contract not found."));

            if (leftC.getCurrentVersionId() == null || rightC.getCurrentVersionId() == null) {
                throw new BusinessException("Both contracts must have an uploaded document version to compare.");
            }
            leftVer = versionRepository.findByIdAndCompanyId(leftC.getCurrentVersionId(), companyId)
                    .orElseThrow(() -> new ResourceNotFoundException("Left document version not found."));
            rightVer = versionRepository.findByIdAndCompanyId(rightC.getCurrentVersionId(), companyId)
                    .orElseThrow(() -> new ResourceNotFoundException("Right document version not found."));
        } else {
            throw new BusinessException("Provide either two version IDs or two contract IDs to compare.");
        }

        Contract leftContract = contractRepository.findByIdAndCompanyId(leftVer.getContractId(), companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Left contract not found."));
        Contract rightContract = contractRepository.findByIdAndCompanyId(rightVer.getContractId(), companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Right contract not found."));

        List<String> leftLines = splitLines(leftVer.getExtractedText());
        List<String> rightLines = splitLines(rightVer.getExtractedText());

        Patch<String> patch = DiffUtils.diff(leftLines, rightLines);
        List<AbstractDelta<String>> deltas = new ArrayList<>(patch.getDeltas());
        deltas.sort(Comparator.comparingInt(d -> d.getSource().getPosition()));

        List<DiffRow> rows = new ArrayList<>();
        int leftIdx = 0;
        int rightIdx = 0;
        int addedLines = 0;
        int removedLines = 0;
        int modifiedLines = 0;
        int unchangedLines = 0;

        for (AbstractDelta<String> delta : deltas) {
            int srcPos = delta.getSource().getPosition();
            int tgtPos = delta.getTarget().getPosition();

            while (leftIdx < srcPos && rightIdx < tgtPos) {
                rows.add(new DiffRow("UNCHANGED", leftIdx + 1, rightIdx + 1, leftLines.get(leftIdx), rightLines.get(rightIdx)));
                leftIdx++;
                rightIdx++;
                unchangedLines++;
            }

            List<String> srcLines = delta.getSource().getLines();
            List<String> tgtLines = delta.getTarget().getLines();

            if (delta.getType() == DeltaType.INSERT) {
                for (int i = 0; i < tgtLines.size(); i++) {
                    rows.add(new DiffRow("ADDED", null, tgtPos + i + 1, "", tgtLines.get(i)));
                    addedLines++;
                }
            } else if (delta.getType() == DeltaType.DELETE) {
                for (int i = 0; i < srcLines.size(); i++) {
                    rows.add(new DiffRow("REMOVED", srcPos + i + 1, null, srcLines.get(i), ""));
                    removedLines++;
                }
            } else if (delta.getType() == DeltaType.CHANGE) {
                int max = Math.max(srcLines.size(), tgtLines.size());
                for (int i = 0; i < max; i++) {
                    Integer lNo = i < srcLines.size() ? srcPos + i + 1 : null;
                    Integer rNo = i < tgtLines.size() ? tgtPos + i + 1 : null;
                    String lText = i < srcLines.size() ? srcLines.get(i) : "";
                    String rText = i < tgtLines.size() ? tgtLines.get(i) : "";
                    String type = (lNo != null && rNo != null) ? "MODIFIED" : (lNo == null ? "ADDED" : "REMOVED");
                    rows.add(new DiffRow(type, lNo, rNo, lText, rText));
                    if ("MODIFIED".equals(type)) modifiedLines++;
                    else if ("ADDED".equals(type)) addedLines++;
                    else removedLines++;
                }
            }

            leftIdx = srcPos + srcLines.size();
            rightIdx = tgtPos + tgtLines.size();
        }

        while (leftIdx < leftLines.size() && rightIdx < rightLines.size()) {
            rows.add(new DiffRow("UNCHANGED", leftIdx + 1, rightIdx + 1, leftLines.get(leftIdx), rightLines.get(rightIdx)));
            leftIdx++;
            rightIdx++;
            unchangedLines++;
        }

        List<MetadataDiff> metadataDiffs = buildMetadataDiffs(leftContract, rightContract);

        return new ComparisonResult(
                new VersionMeta(leftVer.getId(), leftContract.getId(), leftContract.getContractNumber(), leftContract.getTitle(), leftVer.getVersionNumber(), leftVer.getFileName()),
                new VersionMeta(rightVer.getId(), rightContract.getId(), rightContract.getContractNumber(), rightContract.getTitle(), rightVer.getVersionNumber(), rightVer.getFileName()),
                new DiffStats(addedLines, removedLines, modifiedLines, unchangedLines),
                metadataDiffs,
                rows
        );
    }

    private List<MetadataDiff> buildMetadataDiffs(Contract left, Contract right) {
        if (left.getId().equals(right.getId())) {
            return List.of();
        }
        List<MetadataDiff> diffs = new ArrayList<>();
        addMetaDiff(diffs, "Contract Value", left.getCurrency() + " " + left.getContractValue(), right.getCurrency() + " " + right.getContractValue());
        addMetaDiff(diffs, "Status", left.getStatus(), right.getStatus());
        addMetaDiff(diffs, "Type", left.getContractType(), right.getContractType());
        addMetaDiff(diffs, "Effective Date", String.valueOf(left.getEffectiveDate()), String.valueOf(right.getEffectiveDate()));
        addMetaDiff(diffs, "Expiry Date", String.valueOf(left.getExpiryDate()), String.valueOf(right.getExpiryDate()));
        addMetaDiff(diffs, "Renewal Type", left.getRenewalType(), right.getRenewalType());
        addMetaDiff(diffs, "Notice Period (Days)", String.valueOf(left.getNoticePeriodDays()), String.valueOf(right.getNoticePeriodDays()));
        return diffs;
    }

    private void addMetaDiff(List<MetadataDiff> diffs, String field, String leftVal, String rightVal) {
        String l = "null".equals(leftVal) ? "—" : leftVal;
        String r = "null".equals(rightVal) ? "—" : rightVal;
        diffs.add(new MetadataDiff(field, l, r, !Objects.equals(l, r)));
    }

    private List<String> splitLines(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        return Arrays.asList(text.split("\\R"));
    }

    public record VersionMeta(
            UUID versionId,
            UUID contractId,
            String contractNumber,
            String contractTitle,
            int versionNumber,
            String fileName
    ) {}

    public record DiffStats(int addedLines, int removedLines, int modifiedLines, int unchangedLines) {}

    public record MetadataDiff(String field, String leftValue, String rightValue, boolean changed) {}

    public record DiffRow(String type, Integer leftLine, Integer rightLine, String leftText, String rightText) {}

    public record ComparisonResult(
            VersionMeta left,
            VersionMeta right,
            DiffStats stats,
            List<MetadataDiff> metadataDiffs,
            List<DiffRow> rows
    ) {}
}
