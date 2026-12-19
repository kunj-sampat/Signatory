package com.signatory.storage;

import com.signatory.common.BusinessException;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;

/**
 * Lightweight AWS SigV4 S3/Cloudflare-R2 compatible storage client using Java 21 HttpClient.
 * Activated when app.storage.provider is set to 'r2' or 's3'.
 */
public class S3CompatibleStorageProvider implements StorageProvider {

    private static final DateTimeFormatter AMZ_DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'");
    private static final DateTimeFormatter DATE_STAMP_FMT = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final String providerLabel;
    private final String endpoint;
    private final String bucket;
    private final String region;
    private final String accessKey;
    private final String secretKey;
    private final HttpClient httpClient;

    public S3CompatibleStorageProvider(
            String providerLabel,
            String endpoint,
            String bucket,
            String region,
            String accessKey,
            String secretKey
    ) {
        if (isBlank(endpoint) || isBlank(bucket) || isBlank(accessKey) || isBlank(secretKey)) {
            throw new IllegalStateException("S3/R2 storage selected but S3_ENDPOINT, S3_BUCKET, S3_ACCESS_KEY, or S3_SECRET_KEY is missing.");
        }
        this.providerLabel = providerLabel;
        this.endpoint = endpoint.endsWith("/") ? endpoint.substring(0, endpoint.length() - 1) : endpoint;
        this.bucket = bucket.trim();
        this.region = isBlank(region) ? "auto" : region.trim();
        this.accessKey = accessKey.trim();
        this.secretKey = secretKey.trim();
        this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    }

    @Override
    public String providerName() {
        return providerLabel;
    }

    @Override
    public void putObject(String objectKey, byte[] content, String contentType) {
        try {
            HttpRequest req = signedRequest("PUT", objectKey, content, contentType);
            HttpResponse<byte[]> res = httpClient.send(req, HttpResponse.BodyHandlers.ofByteArray());
            if (res.statusCode() < 200 || res.statusCode() >= 300) {
                throw new BusinessException("Remote object storage upload failed (HTTP " + res.statusCode() + ").");
            }
        } catch (BusinessException be) {
            throw be;
        } catch (Exception e) {
            throw new BusinessException("Failed to upload document to remote object storage.");
        }
    }

    @Override
    public Resource getObject(String objectKey) {
        try {
            HttpRequest req = signedRequest("GET", objectKey, new byte[0], null);
            HttpResponse<byte[]> res = httpClient.send(req, HttpResponse.BodyHandlers.ofByteArray());
            if (res.statusCode() == 404) {
                throw new BusinessException("Document file not found in remote storage.");
            }
            if (res.statusCode() < 200 || res.statusCode() >= 300) {
                throw new BusinessException("Remote object storage download failed (HTTP " + res.statusCode() + ").");
            }
            return new ByteArrayResource(res.body());
        } catch (BusinessException be) {
            throw be;
        } catch (Exception e) {
            throw new BusinessException("Failed to fetch document from remote object storage.");
        }
    }

    @Override
    public void deleteObject(String objectKey) {
        try {
            HttpRequest req = signedRequest("DELETE", objectKey, new byte[0], null);
            httpClient.send(req, HttpResponse.BodyHandlers.discarding());
        } catch (Exception ignored) {}
    }

    private HttpRequest signedRequest(String method, String objectKey, byte[] payload, String contentType) throws Exception {
        String cleanKey = objectKey.startsWith("/") ? objectKey.substring(1) : objectKey;
        URI uri = URI.create(endpoint + "/" + bucket + "/" + cleanKey);
        String host = uri.getHost() + (uri.getPort() > 0 ? ":" + uri.getPort() : "");

        ZonedDateTime now = ZonedDateTime.now(ZoneOffset.UTC);
        String amzDate = AMZ_DATE_FMT.format(now);
        String dateStamp = DATE_STAMP_FMT.format(now);
        String payloadHash = sha256Hex(payload);

        StringBuilder canonicalHeaders = new StringBuilder();
        String signedHeaders;
        if (contentType != null) {
            canonicalHeaders.append("content-type:").append(contentType).append("\n");
            canonicalHeaders.append("host:").append(host).append("\n");
            canonicalHeaders.append("x-amz-content-sha256:").append(payloadHash).append("\n");
            canonicalHeaders.append("x-amz-date:").append(amzDate).append("\n");
            signedHeaders = "content-type;host;x-amz-content-sha256;x-amz-date";
        } else {
            canonicalHeaders.append("host:").append(host).append("\n");
            canonicalHeaders.append("x-amz-content-sha256:").append(payloadHash).append("\n");
            canonicalHeaders.append("x-amz-date:").append(amzDate).append("\n");
            signedHeaders = "host;x-amz-content-sha256;x-amz-date";
        }

        String canonicalRequest = method + "\n" + uri.getRawPath() + "\n\n"
                + canonicalHeaders + "\n" + signedHeaders + "\n" + payloadHash;

        String scope = dateStamp + "/" + region + "/s3/aws4_request";
        String stringToSign = "AWS4-HMAC-SHA256\n" + amzDate + "\n" + scope + "\n"
                + sha256Hex(canonicalRequest.getBytes(StandardCharsets.UTF_8));

        byte[] signingKey = getSignatureKey(secretKey, dateStamp, region, "s3");
        String signature = HexFormat.of().formatHex(hmacSha256(signingKey, stringToSign));

        String authorization = "AWS4-HMAC-SHA256 Credential=" + accessKey + "/" + scope
                + ", SignedHeaders=" + signedHeaders + ", Signature=" + signature;

        HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(30))
                .header("x-amz-date", amzDate)
                .header("x-amz-content-sha256", payloadHash)
                .header("Authorization", authorization);

        if (contentType != null) {
            builder.header("Content-Type", contentType);
        }

        return switch (method) {
            case "PUT" -> builder.PUT(HttpRequest.BodyPublishers.ofByteArray(payload)).build();
            case "DELETE" -> builder.DELETE().build();
            default -> builder.GET().build();
        };
    }

    private static byte[] getSignatureKey(String key, String dateStamp, String regionName, String serviceName) throws Exception {
        byte[] kSecret = ("AWS4" + key).getBytes(StandardCharsets.UTF_8);
        byte[] kDate = hmacSha256(kSecret, dateStamp);
        byte[] kRegion = hmacSha256(kDate, regionName);
        byte[] kService = hmacSha256(kRegion, serviceName);
        return hmacSha256(kService, "aws4_request");
    }

    private static byte[] hmacSha256(byte[] key, String data) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256Hex(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
