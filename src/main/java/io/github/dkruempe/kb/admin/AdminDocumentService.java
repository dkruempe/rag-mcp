package io.github.dkruempe.kb.admin;

import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.SourceRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Document listing and enable/disable for the admin UI. */
@Service
@ConditionalOnProperty(name = "kb.admin.enabled", havingValue = "true")
public class AdminDocumentService {

    static final int LIST_LIMIT = 100;

    private final DocumentRepository documents;
    private final SourceRepository sources;
    private final AdminJobService jobs;
    private final AdminAudit audit;

    public AdminDocumentService(DocumentRepository documents, SourceRepository sources,
            AdminJobService jobs, AdminAudit audit) {
        this.documents = documents;
        this.sources = sources;
        this.jobs = jobs;
        this.audit = audit;
    }

    public List<DocumentRecord> list(String query, DocumentStatus status) {
        String safeQuery = query == null || query.isBlank() ? null : query.strip();
        if (safeQuery != null && safeQuery.length() > 200) {
            safeQuery = safeQuery.substring(0, 200);
        }
        return documents.findRecent(safeQuery, status, LIST_LIMIT);
    }

    public Map<Long, String> sourceNames() {
        Map<Long, String> names = new LinkedHashMap<>();
        for (SourceRecord source : sources.findAll()) {
            names.put(source.id(), source.name());
        }
        return names;
    }

    /** Blank or unknown filters mean "all statuses" instead of a 400 page. */
    public static DocumentStatus parseStatus(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return DocumentStatus.valueOf(value.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public AdminJob setEnabled(long id, boolean enabled, String user) {
        DocumentRecord document = documents.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Unknown document: " + id));
        DocumentStatus required = enabled ? DocumentStatus.DISABLED : DocumentStatus.ACTIVE;
        if (document.status() != required) {
            throw new IllegalArgumentException("Document " + id + " is " + document.status()
                    + "; only " + required + " documents can be "
                    + (enabled ? "enabled" : "disabled")
                    + ". Use ingest or retry-failed for other statuses.");
        }
        AdminJob job = jobs.start(AdminJobType.DOCUMENT_STATUS,
                Map.of("document", Long.toString(id),
                        "enabled", Boolean.toString(enabled)), user);
        audit.record(user, enabled ? "document.enable" : "document.disable",
                id + " " + safeTitle(document), "STARTED");
        return job;
    }

    private static String safeTitle(DocumentRecord document) {
        String title = document.title();
        return title == null || title.isBlank() ? document.externalId() : title;
    }
}
