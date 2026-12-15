package com.signatory.storage;

import com.signatory.common.BusinessException;
import com.signatory.config.AppProperties;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;

@Service
public class FileStorageService {

    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("pdf", "docx", "txt", "md");
    private static final Set<String> ALLOWED_MIME_TYPES = Set.of(
            "application/pdf",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "text/plain",
            "text/markdown",
            "application/octet-stream" // some browsers send octet-stream for .md or .docx
    );

    private final Path rootDir;
    private final long maxFileSizeBytes;

    public FileStorageService(AppProperties properties) {
        this.rootDir = Paths.get(properties.storage().rootDir()).toAbsolutePath().normalize();
        this.maxFileSizeBytes = properties.storage().maxFileSizeBytes();
        try {
            Files.createDirectories(this.rootDir);
        } catch (IOException e) {
            throw new IllegalStateException("Could not initialize document storage directory", e);
        }
    }

    public StoredFileResult storeContractDocument(UUID companyId, UUID contractId, int versionNumber, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("Uploaded file cannot be empty.");
        }
        if (file.getSize() > maxFileSizeBytes) {
            throw new BusinessException("File exceeds maximum allowed size of 25MB.");
        }

        String originalName = sanitizeFilename(file.getOriginalFilename());
        String ext = extractExtension(originalName);
        if (!ALLOWED_EXTENSIONS.contains(ext)) {
            throw new BusinessException("Unsupported file type. Allowed formats: PDF, DOCX, TXT, MD.");
        }

        String contentType = file.getContentType() != null ? file.getContentType().toLowerCase() : "application/octet-stream";
        if (!ALLOWED_MIME_TYPES.contains(contentType)) {
            throw new BusinessException("Invalid document MIME type.");
        }

        String relativePath = companyId + "/" + contractId + "/v" + versionNumber + "_" + UUID.randomUUID() + "." + ext;
        Path targetPath = rootDir.resolve(relativePath).normalize();
        if (!targetPath.startsWith(rootDir)) {
            throw new BusinessException("Invalid storage path.");
        }

        try {
            Files.createDirectories(targetPath.getParent());
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, targetPath, StandardCopyOption.REPLACE_EXISTING);
            }
            validateMagicBytes(targetPath, ext);
            String sha256 = computeSha256(targetPath);
            String extractedText = extractText(targetPath, ext);
            String resolvedMime = resolveMimeType(ext, contentType);

            return new StoredFileResult(
                    originalName,
                    relativePath.replace("\\", "/"),
                    resolvedMime,
                    Files.size(targetPath),
                    sha256,
                    extractedText
            );
        } catch (BusinessException be) {
            deleteQuietly(targetPath);
            throw be;
        } catch (IOException e) {
            deleteQuietly(targetPath);
            throw new BusinessException("Failed to process and store uploaded document.");
        }
    }

    public StoredFileResult storeTextDocument(UUID companyId, UUID contractId, int versionNumber, String fileName, String textContent) {
        String safeName = sanitizeFilename(fileName);
        String ext = extractExtension(safeName);
        if (ext.isEmpty()) ext = "txt";
        String relativePath = companyId + "/" + contractId + "/v" + versionNumber + "_" + UUID.randomUUID() + "." + ext;
        Path targetPath = rootDir.resolve(relativePath).normalize();
        try {
            Files.createDirectories(targetPath.getParent());
            byte[] bytes = textContent.getBytes(StandardCharsets.UTF_8);
            Files.write(targetPath, bytes);
            String sha256 = computeSha256(targetPath);
            return new StoredFileResult(
                    safeName,
                    relativePath.replace("\\", "/"),
                    "text/plain",
                    bytes.length,
                    sha256,
                    normalizeExtractedText(textContent)
            );
        } catch (IOException e) {
            deleteQuietly(targetPath);
            throw new BusinessException("Failed to store document.");
        }
    }

    public Resource loadAsResource(String relativePath) {
        try {
            Path resolved = rootDir.resolve(relativePath).normalize();
            if (!resolved.startsWith(rootDir) || !Files.exists(resolved) || !Files.isReadable(resolved)) {
                throw new BusinessException("Document file not found.");
            }
            return new UrlResource(resolved.toUri());
        } catch (MalformedURLException e) {
            throw new BusinessException("Invalid document path.");
        }
    }

    private void validateMagicBytes(Path path, String ext) throws IOException {
        byte[] header = new byte[4];
        try (InputStream in = Files.newInputStream(path)) {
            int read = in.read(header);
            if ("pdf".equals(ext) && (read < 4 || header[0] != '%' || header[1] != 'P' || header[2] != 'D' || header[3] != 'F')) {
                throw new BusinessException("Invalid PDF file signature.");
            }
            if ("docx".equals(ext) && (read < 2 || header[0] != 'P' || header[1] != 'K')) {
                throw new BusinessException("Invalid DOCX archive signature.");
            }
        }
    }

    private String extractText(Path path, String ext) {
        try {
            return switch (ext) {
                case "pdf" -> {
                    try (PDDocument doc = Loader.loadPDF(path.toFile())) {
                        yield normalizeExtractedText(new PDFTextStripper().getText(doc));
                    }
                }
                case "docx" -> {
                    try (InputStream in = Files.newInputStream(path);
                         XWPFDocument doc = new XWPFDocument(in);
                         XWPFWordExtractor extractor = new XWPFWordExtractor(doc)) {
                        yield normalizeExtractedText(extractor.getText());
                    }
                }
                case "txt", "md" -> normalizeExtractedText(Files.readString(path, StandardCharsets.UTF_8));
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

    private String computeSha256(Path path) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192];
            try (InputStream in = Files.newInputStream(path)) {
                int len;
                while ((len = in.read(buffer)) != -1) {
                    digest.update(buffer, 0, len);
                }
            }
            return HexFormat.of().formatHex(digest.digest());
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
            case "txt" -> "text/plain";
            case "md" -> "text/markdown";
            default -> fallback;
        };
    }

    private void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {}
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
