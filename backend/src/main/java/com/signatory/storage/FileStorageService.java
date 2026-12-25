package com.signatory.storage;

import com.signatory.common.BusinessException;
import com.signatory.config.AppProperties;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;

@Service
public class FileStorageService {

    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("pdf", "docx", "txt", "md");
    private static final Set<String> EVIDENCE_EXTENSIONS = Set.of("pdf", "docx", "txt", "md", "png", "jpg", "jpeg");
    private static final Set<String> ALLOWED_MIME_TYPES = Set.of(
            "application/pdf",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "text/plain",
            "text/markdown",
            "image/png",
            "image/jpeg",
            "application/octet-stream"
    );

    private final StorageProvider provider;
    private final VirusScanService virusScanService;
    private final long maxFileSizeBytes;

    public FileStorageService(AppProperties properties, VirusScanService virusScanService) {
        this.virusScanService = virusScanService;
        this.maxFileSizeBytes = properties.storage().maxFileSizeBytes();
        String configuredProvider = properties.storage().provider() != null
                ? properties.storage().provider().trim().toLowerCase()
                : "local";

        if ("r2".equals(configuredProvider) || "s3".equals(configuredProvider)) {
            this.provider = new S3CompatibleStorageProvider(
                    configuredProvider,
                    properties.storage().s3Endpoint(),
                    properties.storage().s3Bucket(),
                    properties.storage().s3Region(),
                    properties.storage().s3AccessKey(),
                    properties.storage().s3SecretKey()
            );
        } else {
            this.provider = new LocalDiskStorageProvider(Paths.get(properties.storage().rootDir()));
        }
    }

    public String activeProviderName() {
        return provider.providerName();
    }

    public StoredFileResult storeContractDocument(UUID companyId, UUID contractId, int versionNumber, MultipartFile file) {
        String objectPrefix = companyId + "/" + contractId + "/v" + versionNumber + "_";
        return storeValidatedFile(file, ALLOWED_EXTENSIONS, "Allowed formats: PDF, DOCX, TXT, MD.", objectPrefix, true);
    }

    /** Stores an obligation proof/evidence document with strict extension and magic-byte validation. */
    public StoredFileResult storeEvidenceDocument(UUID companyId, UUID obligationId, MultipartFile file) {
        String objectPrefix = companyId + "/obligations/" + obligationId + "/ev_";
        return storeValidatedFile(file, EVIDENCE_EXTENSIONS, "Allowed formats: PDF, DOCX, PNG, JPG, TXT, MD.", objectPrefix, false);
    }

    private StoredFileResult storeValidatedFile(
            MultipartFile file,
            Set<String> allowedExts,
            String formatHint,
            String objectPrefix,
            boolean parseText
    ) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("Uploaded file cannot be empty.");
        }
        if (file.getSize() > maxFileSizeBytes) {
            throw new BusinessException("File exceeds maximum allowed size of 25MB.");
        }

        String originalName = sanitizeFilename(file.getOriginalFilename());
        String ext = extractExtension(originalName);
        if (!allowedExts.contains(ext)) {
            throw new BusinessException("Unsupported file type. " + formatHint);
        }

        String contentType = file.getContentType() != null ? file.getContentType().toLowerCase() : "application/octet-stream";
        if (!ALLOWED_MIME_TYPES.contains(contentType)) {
            throw new BusinessException("Invalid document MIME type.");
        }

        try {
            byte[] bytes = file.getBytes();
            validateMagicBytes(bytes, ext);
            virusScanService.scanOrThrow(originalName, bytes);
            String sha256 = computeSha256(bytes);
            String extractedText = parseText ? extractText(bytes, ext) : "";
            String resolvedMime = resolveMimeType(ext, contentType);
            String objectKey = objectPrefix + UUID.randomUUID() + "." + ext;

            provider.putObject(objectKey, bytes, resolvedMime);

            return new StoredFileResult(
                    originalName,
                    objectKey,
                    resolvedMime,
                    bytes.length,
                    sha256,
                    extractedText
            );
        } catch (BusinessException be) {
            throw be;
        } catch (IOException e) {
            throw new BusinessException("Failed to process and store uploaded document.");
        }
    }

    public StoredFileResult storeTextDocument(UUID companyId, UUID contractId, int versionNumber, String fileName, String textContent) {
        String safeName = sanitizeFilename(fileName);
        String ext = extractExtension(safeName);
        if (ext.isEmpty()) ext = "txt";
        String objectKey = companyId + "/" + contractId + "/v" + versionNumber + "_" + UUID.randomUUID() + "." + ext;
        byte[] bytes = textContent.getBytes(StandardCharsets.UTF_8);
        String sha256 = computeSha256(bytes);

        provider.putObject(objectKey, bytes, "text/plain");
        return new StoredFileResult(
                safeName,
                objectKey,
                "text/plain",
                bytes.length,
                sha256,
                normalizeExtractedText(textContent)
        );
    }

    public Resource loadAsResource(String objectKey) {
        return provider.getObject(objectKey);
    }

    private void validateMagicBytes(byte[] bytes, String ext) {
        if ("pdf".equals(ext) && (bytes.length < 4 || bytes[0] != '%' || bytes[1] != 'P' || bytes[2] != 'D' || bytes[3] != 'F')) {
            throw new BusinessException("Invalid PDF file signature.");
        }
        if ("docx".equals(ext) && (bytes.length < 2 || bytes[0] != 'P' || bytes[1] != 'K')) {
            throw new BusinessException("Invalid DOCX archive signature.");
        }
        if ("png".equals(ext) && (bytes.length < 4 || bytes[0] != (byte) 0x89 || bytes[1] != 'P' || bytes[2] != 'N' || bytes[3] != 'G')) {
            throw new BusinessException("Invalid PNG image signature.");
        }
        if (("jpg".equals(ext) || "jpeg".equals(ext)) && (bytes.length < 2 || bytes[0] != (byte) 0xFF || bytes[1] != (byte) 0xD8)) {
            throw new BusinessException("Invalid JPEG image signature.");
        }
    }

    private String extractText(byte[] bytes, String ext) {
        try {
            return switch (ext) {
                case "pdf" -> {
                    try (PDDocument doc = Loader.loadPDF(bytes)) {
                        yield normalizeExtractedText(new PDFTextStripper().getText(doc));
                    }
                }
                case "docx" -> {
                    try (InputStream in = new ByteArrayInputStream(bytes);
                         XWPFDocument doc = new XWPFDocument(in);
                         XWPFWordExtractor extractor = new XWPFWordExtractor(doc)) {
                        yield normalizeExtractedText(extractor.getText());
                    }
                }
                case "txt", "md" -> normalizeExtractedText(new String(bytes, StandardCharsets.UTF_8));
                default -> "";
            };
        } catch (Exception e) {
            return "";
        }
    }

    private String normalizeExtractedText(String raw) {
        if (raw == null) return "";
        return raw.replace("\r\n", "\n").replace("\r", "\n").trim();
    }

    private String computeSha256(byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private String sanitizeFilename(String original) {
        if (original == null || original.isBlank()) {
            return "document.pdf";
        }
        String name = Paths.get(original).getFileName().toString();
        name = name.replaceAll("[^a-zA-Z0-9._-]", "_");
        return name.length() > 200 ? name.substring(name.length() - 200) : name;
    }

    private String extractExtension(String filename) {
        int dot = filename.lastIndexOf('.');
        if (dot < 0 || dot == filename.length() - 1) return "";
        return filename.substring(dot + 1).toLowerCase();
    }

    private String resolveMimeType(String ext, String fallback) {
        return switch (ext) {
            case "pdf" -> "application/pdf";
            case "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            case "png" -> "image/png";
            case "jpg", "jpeg" -> "image/jpeg";
            case "txt" -> "text/plain";
            case "md" -> "text/markdown";
            default -> fallback;
        };
    }

    public record StoredFileResult(
            String fileName,
            String storedRelativePath,
            String mimeType,
            long fileSizeBytes,
            String sha256,
            String extractedText
    ) {}
}
