package io.github.dkruempe.kb.admin;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.ingest.SourceConfig;
import io.github.dkruempe.kb.ingest.SourceConfigCodec;
import io.github.dkruempe.kb.store.SourceRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/** Validated source CRUD for the admin UI. YAML remains bootstrap-only. */
@Service
@ConditionalOnProperty(name = "kb.admin.enabled", havingValue = "true")
public class AdminSourceService {

    /** Matches {@code AdminIngestService.MAX_SOURCE_LENGTH} so name and job source agree. */
    private static final int MAX_NAME_LENGTH = 200;

    private final SourceRepository sources;
    private final AdminJobService jobs;
    private final SourceConfigCodec configCodec;
    private final ObjectMapper mapper = new ObjectMapper();

    public AdminSourceService(SourceRepository sources, AdminJobService jobs,
            SourceConfigCodec configCodec) {
        this.sources = sources;
        this.jobs = jobs;
        this.configCodec = configCodec;
    }

    /**
     * Form values for one source. The structured product/version/lang/recursive
     * fields are merged into {@code configJson}, so the form stays usable
     * without hand-writing JSON while advanced options remain editable.
     */
    public record Form(
            String kind,
            String name,
            String baseUri,
            String licenseTag,
            String product,
            String version,
            String lang,
            boolean recursive,
            String configJson,
            boolean enabled) {
    }

    public List<SourceRecord> all() {
        return sources.findAll();
    }

    public SourceRecord find(long id) {
        return sources.findById(id).orElse(null);
    }

    /** Parsed config for prefilling the edit form; invalid stored JSON uses defaults. */
    public SourceConfig config(SourceRecord source) {
        try {
            return configCodec.parse(source.configJson());
        } catch (IllegalArgumentException e) {
            return SourceConfig.defaults();
        }
    }

    public SourceRecord save(Long id, Form form) {
        SourceRecord existing = id == null ? null : sources.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Unknown source: " + id));
        String safeName = existing != null ? existing.name() : validatedName(form.name());
        String safeLicense = required(form.licenseTag(), "licenseTag");
        SourceKind sourceKind = existing != null ? existing.kind() : parseKind(form.kind());
        if (existing == null) {
            rejectDuplicateName(safeName);
        }
        String baseUri = localBaseUri(sourceKind, blankToNull(form.baseUri()));
        String configJson = mergeConfig(form);
        SourceRecord record = new SourceRecord(
                existing == null ? 0L : existing.id(),
                sourceKind,
                safeName,
                baseUri,
                safeLicense,
                configJson,
                form.enabled(),
                existing == null ? null : existing.lastSyncAt());
        return sources.findById(sources.upsert(record)).orElse(record);
    }

    /**
     * Backwards-compatible entry point that keeps {@code configJson} verbatim
     * for callers that already provide complete JSON.
     */
    public SourceRecord save(Long id, String kind, String name, String baseUri,
            String licenseTag, String configJson, boolean enabled) {
        SourceRecord existing = id == null ? null : sources.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Unknown source: " + id));
        String safeName = existing != null ? existing.name() : validatedName(name);
        String safeLicense = required(licenseTag, "licenseTag");
        SourceKind sourceKind = existing != null ? existing.kind() : parseKind(kind);
        if (existing == null) {
            rejectDuplicateName(safeName);
        }
        String safeBase = localBaseUri(sourceKind, blankToNull(baseUri));
        SourceRecord record = new SourceRecord(
                existing == null ? 0L : existing.id(),
                sourceKind,
                safeName,
                safeBase,
                safeLicense,
                blankToNull(configJson),
                enabled,
                existing == null ? null : existing.lastSyncAt());
        return sources.findById(sources.upsert(record)).orElse(record);
    }

    public SourceRecord setEnabled(long id, boolean enabled) {
        SourceRecord existing = sources.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Unknown source: " + id));
        SourceRecord updated = new SourceRecord(existing.id(), existing.kind(), existing.name(),
                existing.baseUri(), existing.licenseTag(), existing.configJson(), enabled,
                existing.lastSyncAt());
        sources.upsert(updated);
        return updated;
    }

    public AdminJob test(long id, String user) {
        return test(id, 5, 2, user);
    }

    public AdminJob test(long id, int limit, int previewChunks, String user) {
        SourceRecord source = sources.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Unknown source: " + id));
        int safeLimit = Math.max(1, Math.min(100, limit));
        int safePreview = Math.max(0, Math.min(20, previewChunks));
        return jobs.start(AdminJobType.SOURCE_TEST,
                Map.of("source", source.name(),
                        "limit", Integer.toString(safeLimit),
                        "previewChunks", Integer.toString(safePreview)), user);
    }

    public AdminJob ingest(long id, boolean fullRescan, String user) {
        SourceRecord source = sources.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Unknown source: " + id));
        return jobs.start(AdminJobType.INGEST,
                Map.of("source", source.name(),
                        "fullRescan", Boolean.toString(fullRescan)), user);
    }

    private String mergeConfig(Form form) {
        ObjectNode node;
        if (form.configJson() == null || form.configJson().isBlank()) {
            node = mapper.createObjectNode();
        } else {
            try {
                JsonNode parsed = mapper.readTree(form.configJson());
                if (parsed == null || !parsed.isObject()) {
                    throw new IllegalArgumentException("configJson must be a JSON object");
                }
                node = (ObjectNode) parsed;
            } catch (JsonProcessingException e) {
                throw new IllegalArgumentException(
                        "Invalid config JSON: " + e.getOriginalMessage(), e);
            }
        }
        putIfPresent(node, "product", form.product());
        putIfPresent(node, "version", form.version());
        putIfPresent(node, "lang", form.lang());
        node.put("recursive", form.recursive());
        try {
            return mapper.writeValueAsString(node);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Cannot write config JSON", e);
        }
    }

    private static void putIfPresent(ObjectNode node, String field, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        node.put(field, value.strip());
    }

    /**
     * Local directory sources need a base path. Normalising it here keeps the
     * stored root unambiguous; the connector additionally rejects candidates
     * that resolve outside that root.
     */
    private static String localBaseUri(SourceKind kind, String baseUri) {
        if (kind != SourceKind.PDF_DIR && kind != SourceKind.HTML_DIR) {
            return baseUri;
        }
        if (baseUri == null) {
            throw new IllegalArgumentException(
                    "baseUri is required for " + kind.name() + " sources");
        }
        try {
            Path path = baseUri.startsWith("file:")
                    ? Path.of(URI.create(baseUri))
                    : Path.of(baseUri);
            return path.toAbsolutePath().normalize().toString();
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Invalid source path: " + baseUri);
        }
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

    /** Same rule as the ingest job's source parameter: bounded and control-free. */
    private static String validatedName(String value) {
        String name = required(value, "name");
        if (name.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException(
                    "name must be at most " + MAX_NAME_LENGTH + " characters");
        }
        if (name.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("name must not contain control characters");
        }
        return name;
    }

    private void rejectDuplicateName(String name) {
        List<SourceRecord> existing = sources.findAllByName(name);
        if (existing.isEmpty()) {
            return;
        }
        String kinds = existing.stream()
                .map(source -> source.kind().name())
                .distinct()
                .sorted()
                .collect(Collectors.joining(", "));
        throw new IllegalArgumentException(
                "Source name '" + name + "' is already used by kind " + kinds);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
