package com.signatory.common;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

public final class DownloadHeaderUtil {

    private DownloadHeaderUtil() {}

    /**
     * Builds an RFC 6266 / RFC 5987 Content-Disposition header without RFC 2047 (=?UTF-8?Q?...?=) encoding
     * so browsers and fetch clients always save clean filenames.
     */
    public static String contentDisposition(String dispositionType, String rawFilename) {
        String clean = (rawFilename == null || rawFilename.isBlank()) ? "download" : rawFilename.trim();
        clean = clean.replaceAll("[\\r\\n\\\\\"]", "_");
        String asciiFallback = clean.replaceAll("[^a-zA-Z0-9._-]", "_");
        String utf8Encoded = URLEncoder.encode(clean, StandardCharsets.UTF_8).replace("+", "%20");
        return String.format("%s; filename=\"%s\"; filename*=UTF-8''%s", dispositionType, asciiFallback, utf8Encoded);
    }
}
