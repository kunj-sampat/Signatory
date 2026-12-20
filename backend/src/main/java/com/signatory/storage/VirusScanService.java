package com.signatory.storage;

/**
 * Antivirus / malware scanning hook for uploaded contract artifacts.
 * Implement against ClamAV, AWS GuardDuty S3 malware scanning, or Cloudflare security scanning in production.
 */
public interface VirusScanService {
    void scanOrThrow(String filename, byte[] bytes);
}
