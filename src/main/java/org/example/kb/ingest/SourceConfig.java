package org.example.kb.ingest;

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
        Integer pageSize) {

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
    }

    /** Backwards-compatible constructor for sources without repository options. */
    public SourceConfig(String product, String version, String lang, String mainSelector,
            String includeGlob, String excludeGlob, Boolean recursive) {
        this(product, version, lang, mainSelector, includeGlob, excludeGlob, recursive,
                null, null, null, null, null, null, null, null, null, null, null);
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

    public static SourceConfig defaults() {
        return new SourceConfig(null, null, "en", null, null, null, true);
    }
}
