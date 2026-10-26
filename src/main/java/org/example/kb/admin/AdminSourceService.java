package org.example.kb.admin;

import org.example.kb.domain.SourceKind;
import org.example.kb.domain.SourceRecord;
import org.example.kb.store.SourceRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Validated source CRUD for the admin UI. YAML remains bootstrap-only. */
@Service
@ConditionalOnProperty(name = "kb.admin.enabled", havingValue = "true")
public class AdminSourceService {

    private final SourceRepository sources;
    private final AdminJobService jobs;

    public AdminSourceService(SourceRepository sources, AdminJobService jobs) {
        this.sources = sources;
        this.jobs = jobs;
    }

    public List<SourceRecord> all() {
        return sources.findAll();
    }

    public SourceRecord save(Long id, String kind, String name, String baseUri,
            String licenseTag, String configJson, boolean enabled) {
        SourceRecord existing = id == null ? null : sources.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Unknown source: " + id));
        String safeName = existing != null ? existing.name() : required(name, "name");
        String safeLicense = required(licenseTag, "licenseTag");
        SourceKind sourceKind = existing != null ? existing.kind() : parseKind(kind);
        SourceRecord record = new SourceRecord(
                existing == null ? 0L : existing.id(),
                sourceKind,
                safeName,
                blankToNull(baseUri),
                safeLicense,
                blankToNull(configJson),
                enabled,
                existing == null ? null : existing.lastSyncAt());
        return sources.findById(sources.upsert(record)).orElse(record);
    }

    public AdminJob test(long id, String user) {
        SourceRecord source = sources.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Unknown source: " + id));
        return jobs.start(AdminJobType.SOURCE_TEST,
                Map.of("source", source.name(), "limit", "1"), user);
    }

    public AdminJob ingest(long id, boolean fullRescan, String user) {
        SourceRecord source = sources.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Unknown source: " + id));
        return jobs.start(AdminJobType.INGEST,
                Map.of("source", source.name(),
                        "fullRescan", Boolean.toString(fullRescan)), user);
    }

    private static SourceKind parseKind(String kind) {
        if (kind == null || kind.isBlank()) {
            throw new IllegalArgumentException("kind is required");
        }
        try {
            return SourceKind.valueOf(kind.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unknown source kind: " + kind);
        }
    }

    private static String required(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.strip();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
