package com.signatory.storage;

import com.signatory.common.BusinessException;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;

@Service
public class DefaultVirusScanService implements VirusScanService {

    private static final String EICAR_PREFIX = "X5O!P%@AP[4\\PZX54(P^)7CC)7}$EICAR";

    @Override
    public void scanOrThrow(String filename, byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            return;
        }
        // Reject Windows PE executables ("MZ") or Linux ELF binaries disguised as documents
        if (bytes.length >= 2 && bytes[0] == 'M' && bytes[1] == 'Z') {
            throw new BusinessException("Security policy rejected disguised executable content.");
        }
        if (bytes.length >= 4 && bytes[0] == 0x7F && bytes[1] == 'E' && bytes[2] == 'L' && bytes[3] == 'F') {
            throw new BusinessException("Security policy rejected binary ELF payload.");
        }
        // Reject standard EICAR test virus signature if present in leading bytes
        int probeLen = Math.min(bytes.length, 512);
        String head = new String(bytes, 0, probeLen, StandardCharsets.US_ASCII);
        if (head.contains(EICAR_PREFIX)) {
            throw new BusinessException("Uploaded file triggered malware scan protection.");
        }
    }
}
