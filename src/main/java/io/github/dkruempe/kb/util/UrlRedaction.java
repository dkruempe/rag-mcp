package io.github.dkruempe.kb.util;

import java.net.URI;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Redacts credentials and tokens from a URL before it reaches a public page,
 * an MCP response or a persisted message.
 *
 * <p>Scheme-bearing URLs lose userinfo, query and fragment but keep scheme,
 * host, port and path. scp-like remotes ({@code user@host:path} and
 * {@code user:pass@host:path}) lose the userinfo and any query/fragment suffix;
 * the separator is the last {@code @} before the first path/query delimiter, so
 * passwords that contain {@code @} are handled. Local paths are returned
 * unchanged. When a scheme-bearing string does not
 * parse as a URI, the userinfo and query/fragment are stripped conservatively
 * instead of returning the original secret. A host-less {@code http(s)},
 * {@code ssh} or {@code git} URI is reported as {@code <invalid-url>} instead
 * of echoing its path.</p>
 */
public final class UrlRedaction {

    private static final Pattern SCHEME = Pattern.compile("^([A-Za-z][A-Za-z0-9+.-]*)://(.*)$");

    private static final Pattern WINDOWS_DRIVE = Pattern.compile("^[A-Za-z]:[\\\\/].*");

    /** Schemes where a missing host means the URI is unusable, not a local path. */
    private static final Set<String> HOSTLESS_INVALID_SCHEMES =
            Set.of("http", "https", "ssh", "git");

    private UrlRedaction() {
    }

    /**
     * @return the display-safe form of {@code value}; null and blank values are
     *         returned unchanged
     */
    public static String safe(String value) {
        if (value == null || value.isBlank()) {
            return value;
        }
        String trimmed = value.strip();
        String redacted;
        Matcher scheme = SCHEME.matcher(trimmed);
        if (scheme.matches()) {
            redacted = redactScheme(trimmed, scheme.group(1));
        } else if (isLocalPath(trimmed)) {
            return value;
        } else {
            redacted = redactUnschemed(trimmed);
            if (redacted == null) {
                return value;
            }
        }
        return redacted.equals(trimmed) ? value : redacted;
    }

    private static boolean isLocalPath(String value) {
        return value.startsWith("/")
                || value.startsWith("./")
                || value.startsWith("../")
                || WINDOWS_DRIVE.matcher(value).matches();
    }

    private static String redactScheme(String value, String scheme) {
        if (HOSTLESS_INVALID_SCHEMES.contains(scheme.toLowerCase(Locale.ROOT))) {
            URI parsed = null;
            try {
                parsed = URI.create(value);
            } catch (IllegalArgumentException ignored) {
                // An unparseable URI is handled conservatively below.
            }
            if (parsed != null && (parsed.getHost() == null || parsed.getHost().isBlank())) {
                return "<invalid-url>";
            }
        }
        try {
            URI uri = URI.create(value);
            StringBuilder out = new StringBuilder(scheme).append("://");
            String host = uri.getHost();
            if (host != null) {
                out.append(host);
                if (uri.getPort() >= 0) {
                    out.append(':').append(uri.getPort());
                }
            } else if (uri.getRawAuthority() != null) {
                out.append(withoutUserInfo(uri.getRawAuthority()));
            }
            if (uri.getRawPath() != null) {
                out.append(uri.getRawPath());
            }
            return out.toString();
        } catch (IllegalArgumentException e) {
            return stripConservatively(scheme, value.substring(scheme.length() + 3));
        }
    }

    /**
     * Strips userinfo and any query/fragment suffix from a string without a
     * scheme. The userinfo separator is the <em>last</em> {@code @} before the
     * first {@code /}, {@code ?} or {@code #}, so a password containing
     * {@code @} cannot leave part of the credential behind. An unschemed
     * non-local value also loses its query/fragment even when it carries no
     * userinfo; local paths are returned unchanged before this method runs.
     */
    private static String redactUnschemed(String value) {
        int delimiter = firstDelimiter(value);
        int searchEnd = delimiter < 0 ? value.length() : delimiter;
        int at = value.lastIndexOf('@', searchEnd - 1);
        String withoutUserInfo = at >= 0 ? value.substring(at + 1) : value;
        String stripped = stripQueryAndFragment(withoutUserInfo);
        return stripped.equals(value) ? null : stripped;
    }

    private static int firstDelimiter(String value) {
        int result = -1;
        for (char delimiter : new char[] {'/', '?', '#'}) {
            int index = value.indexOf(delimiter);
            if (index >= 0 && (result < 0 || index < result)) {
                result = index;
            }
        }
        return result;
    }

    private static String stripQueryAndFragment(String value) {
        int end = value.length();
        int hash = value.indexOf('#');
        if (hash >= 0) {
            end = hash;
        }
        int query = value.indexOf('?');
        if (query >= 0 && query < end) {
            end = query;
        }
        return value.substring(0, end);
    }

    private static String withoutUserInfo(String authority) {
        int at = authority.lastIndexOf('@');
        return at >= 0 ? authority.substring(at + 1) : authority;
    }

    private static String stripConservatively(String scheme, String rest) {
        String value = rest;
        int delimiter = firstDelimiter(value);
        int searchEnd = delimiter < 0 ? value.length() : delimiter;
        int at = value.lastIndexOf('@', searchEnd - 1);
        if (at >= 0) {
            value = value.substring(at + 1);
        }
        value = stripQueryAndFragment(value);
        if (value.isEmpty() || value.startsWith("/") || value.startsWith("?")
                || value.startsWith("#")) {
            return "<invalid-url>";
        }
        return scheme + "://" + value;
    }
}
