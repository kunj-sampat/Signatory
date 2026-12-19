package com.signatory.storage;

import com.signatory.common.BusinessException;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;

import java.io.IOException;
import java.net.MalformedURLException;
import java.nio.file.Files;
import java.nio.file.Path;

public class LocalDiskStorageProvider implements StorageProvider {

    private final Path rootDir;

    public LocalDiskStorageProvider(Path rootDir) {
        this.rootDir = rootDir.toAbsolutePath().normalize();
        try {
            Files.createDirectories(this.rootDir);
        } catch (IOException e) {
            throw new IllegalStateException("Could not initialize local document storage directory", e);
        }
    }

    @Override
    public String providerName() {
        return "local";
    }

    @Override
    public void putObject(String objectKey, byte[] content, String contentType) {
        Path target = resolveSafe(objectKey);
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, content);
        } catch (IOException e) {
            throw new BusinessException("Failed to write document to local storage.");
        }
    }

    @Override
    public Resource getObject(String objectKey) {
        try {
            Path resolved = resolveSafe(objectKey);
            if (!Files.exists(resolved) || !Files.isReadable(resolved)) {
                throw new BusinessException("Document file not found.");
            }
            return new UrlResource(resolved.toUri());
        } catch (MalformedURLException e) {
            throw new BusinessException("Invalid document path.");
        }
    }

    @Override
    public void deleteObject(String objectKey) {
        try {
            Files.deleteIfExists(resolveSafe(objectKey));
        } catch (IOException ignored) {}
    }

    private Path resolveSafe(String objectKey) {
        Path target = rootDir.resolve(objectKey).normalize();
        if (!target.startsWith(rootDir)) {
            throw new BusinessException("Invalid storage path.");
        }
        return target;
    }
}
