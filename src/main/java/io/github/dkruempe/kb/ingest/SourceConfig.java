package io.github.dkruempe.kb.ingest;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Optional per-source configuration stored as JSON in {@code source.config_json}.
 * Every field has a safe default, so an empty object is valid.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record SourceConfig(
        String product,
        String version,
        String lang,
        String mainSelector,
        String includeGlob,
        String excludeGlob,
        Boolean recursive,
        String ref,
        String subdir,
        Boolean shallow,
        Boolean update,
        String spaceKey,
        String auth,
        String username,
        String tokenEnv,
        Boolean incremental,
        String cql,
        Integer pageSize,
        String sitemap,
        Integer maxPages,
        Integer requestDelayMs,
        String userAgent,
        List<String> includeGlobs,
        List<String> excludeGlobs,
        Integer maxDepth) {

    public SourceConfig {
        if (lang == null || lang.isBlank()) {
            lang = "en";
        }
        if (mainSelector == null || mainSelector.isBlank()) {
            mainSelector = "main, article, [role=main], body";
        }
        if (includeGlob == null || includeGlob.isBlank()) {
            includeGlob = "*";
        }
        if (excludeGlob == null) {
            excludeGlob = "";
        }
        if (recursive == null) {
            recursive = true;
        }
        if (ref == null || ref.isBlank()) {
            ref = "main";
        }
        if (subdir == null) {
            subdir = "";
        }
        if (shallow == null) {
            shallow = true;
        }
        if (update == null) {
            update = true;
        }
        if (auth == null || auth.isBlank()) {
            auth = "bearer";
        }
        if (tokenEnv == null || tokenEnv.isBlank()) {
            tokenEnv = "CONFLUENCE_TOKEN";
        }
        if (incremental == null) {
            incremental = true;
        }
        if (pageSize == null || pageSize < 1) {
            pageSize = 100;
        }
        if (maxPages == null || maxPages < 0) {
            maxPages = 0;
        }
        if (requestDelayMs == null || requestDelayMs < 0) {
            requestDelayMs = 1000;
        }
        if (maxDepth == null || maxDepth < 0) {
            maxDepth = 3;
        }
        includeGlobs = normalizeGlobs(includeGlobs);
        excludeGlobs = normalizeGlobs(excludeGlobs);
    }

    /**
     * Drops null/blank entries and trims the rest, so a list of empty strings
     * behaves like no filter instead of matching nothing. An explicit empty
     * list then falls back to the singular {@code includeGlob}.
     */
    private static List<String> normalizeGlobs(List<String> globs) {
        if (globs == null || globs.isEmpty()) {
            return List.of();
        }
        return globs.stream()
                .filter(glob -> glob != null)
                .map(String::strip)
                .filter(glob -> !glob.isEmpty())
                .toList();
    }

    /** Backwards-compatible constructor for sources without repository options. */
    public SourceConfig(String product, String version, String lang, String mainSelector,
            String includeGlob, String excludeGlob, Boolean recursive) {
        this(product, version, lang, mainSelector, includeGlob, excludeGlob, recursive,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null);
    }

    /**
     * Globs evaluated by the connectors. An explicit list wins over the singular
     * {@code includeGlob}; the singular field keeps old configurations working.
     */
    public List<String> includeGlobsOrDefault() {
        return includeGlobs.isEmpty() ? List.of(includeGlob) : includeGlobs;
    }

    /** See {@link #includeGlobsOrDefault()}; a blank singular glob means no filter. */
    public List<String> excludeGlobsOrDefault() {
        if (!excludeGlobs.isEmpty()) {
            return excludeGlobs;
        }
        return excludeGlob.isBlank() ? List.of() : List.of(excludeGlob);
    }

    public boolean recursiveEnabled() {
        return Boolean.TRUE.equals(recursive);
    }

    public boolean shallowEnabled() {
        return Boolean.TRUE.equals(shallow);
    }

    public boolean updateEnabled() {
        return Boolean.TRUE.equals(update);
    }

    public boolean incrementalEnabled() {
        return Boolean.TRUE.equals(incremental);
    }

    public int pageSizeOrDefault() {
        return pageSize == null ? 100 : pageSize;
    }

    public int maxPagesOrDefault() {
        return maxPages == null ? 0 : maxPages;
    }

    public long requestDelayMillis() {
        return requestDelayMs == null ? 1000L : requestDelayMs;
    }

    public String userAgentOrDefault() {
        return userAgent == null || userAgent.isBlank()
                ? "kb-ingest/1.0 (local knowledge base; contact: ops@example.org)"
                : userAgent;
    }

    public int maxDepthOrDefault() {
        return maxDepth == null ? 3 : maxDepth;
    }

    public static SourceConfig defaults() {
        return new SourceConfig(null, null, "en", null, null, null, true);
    }
}
