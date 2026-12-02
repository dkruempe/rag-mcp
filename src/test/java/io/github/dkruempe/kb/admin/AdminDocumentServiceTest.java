package io.github.dkruempe.kb.admin;

import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.SourceRepository;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdminDocumentServiceTest {

    private final DocumentRepository documents = mock(DocumentRepository.class);
    private final SourceRepository sources = mock(SourceRepository.class);
    private final AdminJobService jobs = mock(AdminJobService.class);
    private final AdminAudit audit = mock(AdminAudit.class);
    private final AdminDocumentService service = new AdminDocumentService(documents, sources,
            jobs, audit);

    @Test
    void disablingAnActiveDocumentStartsAStatusJobAndAuditsIt() {
        when(documents.findById(9L)).thenReturn(Optional.of(document(9L,
                DocumentStatus.ACTIVE)));
        when(jobs.start(any(), any(), any())).thenReturn(job());

        AdminJob started = service.setEnabled(9L, false, "admin");

        assertThat(started.id()).isEqualTo("job");
        verify(jobs).start(AdminJobType.DOCUMENT_STATUS,
                Map.of("document", "9", "enabled", "false"), "admin");
        verify(audit).record("admin", "document.disable", "9 Manual", "STARTED");
    }

    @Test
    void enablingADisabledDocumentStartsAStatusJob() {
        when(documents.findById(9L)).thenReturn(Optional.of(document(9L,
                DocumentStatus.DISABLED)));
        when(jobs.start(any(), any(), any())).thenReturn(job());

        service.setEnabled(9L, true, "admin");

        verify(jobs).start(AdminJobType.DOCUMENT_STATUS,
                Map.of("document", "9", "enabled", "true"), "admin");
        verify(audit).record("admin", "document.enable", "9 Manual", "STARTED");
    }

    @Test
    void rejectsStatusTransitionsThatNeedIngestionOrRetry() {
        when(documents.findById(9L)).thenReturn(Optional.of(document(9L,
                DocumentStatus.DELETED)));

        assertThatThrownBy(() -> service.setEnabled(9L, false, "admin"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("only ACTIVE");
        assertThatThrownBy(() -> service.setEnabled(9L, true, "admin"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("only DISABLED");
    }

    @Test
    void listsDocumentsWithTheStatusFilterAndSourceNames() {
        when(documents.findRecent("manual", DocumentStatus.ACTIVE, 100))
                .thenReturn(List.of(document(9L, DocumentStatus.ACTIVE)));
        when(sources.findAll()).thenReturn(List.of(new SourceRecord(2L, SourceKind.PDF_DIR,
                "ibm-db2", "/documents/db2", "IBM_COPYRIGHT", "{}", true, null)));

        assertThat(service.list("  manual  ", DocumentStatus.ACTIVE)).hasSize(1);
        assertThat(service.sourceNames()).containsEntry(2L, "ibm-db2");
        assertThat(AdminDocumentService.parseStatus("disabled"))
                .isEqualTo(DocumentStatus.DISABLED);
        assertThat(AdminDocumentService.parseStatus("nope")).isNull();
    }

    private static DocumentRecord document(long id, DocumentStatus status) {
        Instant now = Instant.now();
        return new DocumentRecord(id, 2L, "manual.pdf", "file:/docs/manual.pdf", "Manual",
                "db2", "11.5", "en", "application/pdf", "IBM_COPYRIGHT", "hash",
                null, null, null, 1L, status, now, now);
    }

    private static AdminJob job() {
        return new AdminJob("job", AdminJobType.DOCUMENT_STATUS, AdminJobStatus.RUNNING,
                "{}", "Running", "admin", Instant.now(), null, null, null, 0, 0, "items",
                0, null, null);
    }
}
