package com.signatory.storage;

import org.springframework.core.io.Resource;

public interface StorageProvider {
    String providerName();
    void putObject(String objectKey, byte[] content, String contentType);
    Resource getObject(String objectKey);
    void deleteObject(String objectKey);
}
