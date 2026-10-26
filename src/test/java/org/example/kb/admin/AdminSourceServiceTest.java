package org.example.kb.admin;

import org.example.kb.domain.SourceKind;
import org.example.kb.domain.SourceRecord;
import org.example.kb.store.SourceRepository;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AdminSourceServiceTest {

    private final SourceRepository sources = mock(SourceRepository.class);
    private final AdminJobService jobs = mock(AdminJobService.class);
    private final AdminSourceService service = new AdminSourceService(sources, jobs);

    @Test
    void createsASourceWithValidatedDefaults() {
        when(sources.upsert(any())).thenReturn(7L);
        when(sources.findById(7L)).thenReturn(java.util.Optional.of(new SourceRecord(
                7L, SourceKind.HTML_DIR, "docs", "/docs", "COMPANY_INTERNAL", "{}",
                true, null)));

        SourceRecord saved = service.save(null, "html_dir", " docs ", "/docs",
                "COMPANY_INTERNAL", "{}", true);

        assertThat(saved.id()).isEqualTo(7L);
        assertThat(saved.kind()).isEqualTo(SourceKind.HTML_DIR);
        assertThat(saved.name()).isEqualTo("docs");
    }

    @Test
    void editKeepsKindAndNameWhenTheyAreNotSubmitted() {
        SourceRecord existing = new SourceRecord(7L, SourceKind.PDF_DIR, "docs", "/old",
                "COMPANY_INTERNAL", "{}", true, null);
        when(sources.findById(7L)).thenReturn(java.util.Optional.of(existing));
        when(sources.upsert(any())).thenReturn(7L);
        SourceRecord updated = new SourceRecord(7L, SourceKind.PDF_DIR, "docs", "/new",
                "COMPANY_INTERNAL", "{\"lang\":\"en\"}", false, null);
        when(sources.findById(7L)).thenReturn(java.util.Optional.of(existing),
                java.util.Optional.of(updated));

        SourceRecord saved = service.save(7L, null, null, "/new", "COMPANY_INTERNAL",
                "{\"lang\":\"en\"}", false);

        assertThat(saved.kind()).isEqualTo(SourceKind.PDF_DIR);
        assertThat(saved.name()).isEqualTo("docs");
        assertThat(saved.baseUri()).isEqualTo("/new");
        assertThat(saved.enabled()).isFalse();
    }

    @Test
    void rejectsUnknownKindAndBlankName() {
        assertThatThrownBy(() -> service.save(null, "nope", "docs", null,
                "COMPANY_INTERNAL", "{}", true))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unknown source kind");
        assertThatThrownBy(() -> service.save(null, "HTML_DIR", " ",
                null, "COMPANY_INTERNAL", "{}", true))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("name is required");
    }

    @Test
    void sourceTestAndIngestUseTheAdminJobService() {
        SourceRecord source = new SourceRecord(7L, SourceKind.PDF_DIR, "docs", "/docs",
                "COMPANY_INTERNAL", "{}", true, Instant.now());
        when(sources.findById(7L)).thenReturn(java.util.Optional.of(source));
        when(jobs.start(any(), any(), any())).thenReturn(new AdminJob(
                "job", AdminJobType.SOURCE_TEST, AdminJobStatus.RUNNING, "{}", "Running",
                "admin", Instant.now(), null, null, null, 0, 0, "items", 0, null, null));

        assertThat(service.test(7L, "admin").id()).isEqualTo("job");
        assertThat(service.ingest(7L, true, "admin").id()).isEqualTo("job");
    }
}
