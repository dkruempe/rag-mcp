package io.github.dkruempe.kb.ingest.connector;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpResponse;
import java.util.Locale;

/**
 * Shared HTTP helpers for the connectors: bounded body reads, safe URL display,
 * retry delays and normalized origin comparison.
 */
final class HttpSupport {

    private static final long MAX_RETRY_AFTER_MILLIS = 10_000L;

    private HttpSupport() {
    }

    /**
     * Reads at most {@code limit} bytes. Throws {@link ConnectorException} as
     * soon as the body exceeds the limit, so an oversized response is never
     * buffered in full.
     */
    static byte[] readBounded(InputStream input, long limit, String description) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        long total = 0;
        int read;
        while ((read = input.read(chunk)) != -1) {
            total += read;
            if (total > limit) {
                throw new ConnectorException(description + " exceeds the " + limit
                        + "-byte limit");
            }
            buffer.write(chunk, 0, read);
        }
        return buffer.toByteArray();
    }

    static void closeQuietly(HttpResponse<?> response) {
        Object body = response == null ? null : response.body();
        if (body instanceof java.io.Closeable closeable) {
            try {
                closeable.close();
            } catch (IOException e) {
                // Nothing useful to do while discarding a response body.
            }
        }
    }

    /**
     * Scheme + host + port + path without userinfo, query string or fragment,
     * so tokens and other secrets never reach logs, exceptions or persisted
     * skip messages. A host-less {@code http(s)} URI is reported as
     * {@code <invalid-url>} instead of echoing its path.
     */
    static String safeUrl(String url) {
        URI uri;
        try {
            uri = URI.create(url);
        } catch (RuntimeException e) {
            return "<invalid-url>";
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (("http".equals(scheme) || "https".equals(scheme))
                && (uri.getHost() == null || uri.getHost().isBlank())) {
            return "<invalid-url>";
        }
        StringBuilder out = new StringBuilder();
        if (uri.getScheme() != null) {
            out.append(scheme).append("://");
        }
        if (uri.getHost() != null) {
            out.append(uri.getHost().toLowerCase(Locale.ROOT));
        }
        if (uri.getPort() >= 0) {
            out.append(':').append(uri.getPort());
        }
        if (uri.getRawPath() != null) {
            out.append(uri.getRawPath());
        }
        return out.isEmpty() ? "<relative-url>" : out.toString();
    }

    /**
     * Parses a {@code Retry-After} header (seconds) into a bounded delay:
     * at least 100 ms, at most 10 s, {@code 500 ms * attempt} when the header
     * is absent and the historical 1 s fallback when it is not a number.
     */
    static long retryAfterMillis(String retryAfterHeader, int attempt) {
        if (retryAfterHeader == null || retryAfterHeader.isBlank()) {
            return 500L * attempt;
        }
        try {
            long millis = Long.parseLong(retryAfterHeader.strip()) * 1000L;
            return Math.min(MAX_RETRY_AFTER_MILLIS, Math.max(100L, millis));
        } catch (NumberFormatException e) {
            return 1000L;
        }
    }

    /** Normalized origin: lowercase scheme/host (without {@code www.}) and effective port. */
    record Origin(String scheme, String host, int port) {
    }

    static Origin originOf(URI uri) {
        String scheme = uri.getScheme() == null
                ? ""
                : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            throw new ConnectorException("Unsupported URL scheme '" + scheme + "' for "
                    + safeUrl(uri.toString()));
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new ConnectorException("URL has no host: " + safeUrl(uri.toString()));
        }
        host = host.toLowerCase(Locale.ROOT);
        if (host.startsWith("www.")) {
            host = host.substring(4);
        }
        int port = uri.getPort();
        if (port < 0) {
            port = "https".equals(scheme) ? 443 : 80;
        }
        return new Origin(scheme, host, port);
    }

    static boolean sameOrigin(URI first, URI second) {
        return originOf(first).equals(originOf(second));
    }
}
