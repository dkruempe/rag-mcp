package io.github.dkruempe.kb.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.ingest.SourceConfig;
import io.github.dkruempe.kb.ingest.SourceConfigCodec;
import io.github.dkruempe.kb.store.SourceRepository;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdminSourceServiceTest {

    private final SourceRepository sources = mock(SourceRepository.class);
    private final AdminJobService jobs = mock(AdminJobService.class);
    private final AdminSourceService service = new AdminSourceService(sources, jobs,
            new SourceConfigCodec(new ObjectMapper()));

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
    void rejectsCreatingASourceWhoseNameIsAlreadyUsedByTheSameKind() {
        when(sources.findAllByName("docs")).thenReturn(List.of(new SourceRecord(
                7L, SourceKind.HTML_DIR, "docs", "/docs", "COMPANY_INTERNAL", "{}",
                true, null)));

        assertThatThrownBy(() -> service.save(null, "html_dir", "docs", "/docs",
                "COMPANY_INTERNAL", "{}", true))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Source name 'docs' is already used by kind")
                .hasMessageContaining("HTML_DIR");
        verify(sources, never()).upsert(any());
    }

    @Test
    void rejectsCreatingASourceWhoseNameIsAlreadyUsedByAnotherKind() {
        when(sources.findAllByName("docs")).thenReturn(List.of(new SourceRecord(
                7L, SourceKind.PDF_DIR, "docs", "/docs", "COMPANY_INTERNAL", "{}",
                true, null)));

        assertThatThrownBy(() -> service.save(null, new AdminSourceService.Form(
                "HTML_DIR", "docs", "/docs", "COMPANY_INTERNAL", null, null, null,
                false, "{}", true)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Source name 'docs' is already used by kind")
                .hasMessageContaining("PDF_DIR");
        verify(sources, never()).upsert(any());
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
        verify(sources, never()).findAllByName(anyString());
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
    void rejectsNamesThatAreTooLongOrContainControlCharacters() {
        assertThatThrownBy(() -> service.save(null, "HTML_DIR", "a".repeat(201),
                "/docs", "COMPANY_INTERNAL", "{}", true))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at most 200 characters");
        assertThatThrownBy(() -> service.save(null, "HTML_DIR", "bad\nname",
                "/docs", "COMPANY_INTERNAL", "{}", true))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("control characters");
        verify(sources, never()).upsert(any());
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

    @Test
    void structuredFormMergesConfigAndNormalisesThePath() {
        java.util.concurrent.atomic.AtomicReference<SourceRecord> saved =
                new java.util.concurrent.atomic.AtomicReference<>();
        when(sources.findById(7L)).thenAnswer(invocation ->
                java.util.Optional.ofNullable(saved.get()));
        when(sources.upsert(any())).thenAnswer(invocation -> {
            saved.set(invocation.getArgument(0));
            return 7L;
        });

        SourceRecord record = service.save(null, new AdminSourceService.Form(
                "PDF_DIR", "ibm-db2", "/docs/../handbooks", "IBM_COPYRIGHT",
                "db2", "11.5", "en", true, "{\"includeGlob\":\"*.pdf\"}", true));

        assertThat(record.kind()).isEqualTo(SourceKind.PDF_DIR);
        assertThat(record.baseUri()).isEqualTo("/handbooks");
        assertThat(record.enabled()).isTrue();
        SourceConfig config = service.config(record);
        assertThat(config.product()).isEqualTo("db2");
        assertThat(config.version()).isEqualTo("11.5");
        assertThat(config.lang()).isEqualTo("en");
        assertThat(config.recursiveEnabled()).isTrue();
        assertThat(config.includeGlob()).isEqualTo("*.pdf");
    }

    @Test
    void localDirectorySourcesRequireABasePath() {
        assertThatThrownBy(() -> service.save(null, "HTML_DIR", "docs", " ",
                "COMPANY_INTERNAL", "{}", true))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("baseUri is required");
    }

    @Test
    void enablingAndDisablingASourceKeepsItsConfiguration() {
        SourceRecord existing = new SourceRecord(7L, SourceKind.PDF_DIR, "docs", "/docs",
                "COMPANY_INTERNAL", "{\"product\":\"db2\"}", true, Instant.now());
        when(sources.findById(7L)).thenReturn(java.util.Optional.of(existing));

        SourceRecord disabled = service.setEnabled(7L, false);

        assertThat(disabled.enabled()).isFalse();
        assertThat(disabled.configJson()).isEqualTo(existing.configJson());
        assertThat(disabled.baseUri()).isEqualTo("/docs");
        verify(sources).upsert(disabled);
    }

    @Test
    void testActionPassesClampedPreviewParameters() {
        SourceRecord source = new SourceRecord(7L, SourceKind.PDF_DIR, "docs", "/docs",
                "COMPANY_INTERNAL", "{}", true, Instant.now());
        when(sources.findById(7L)).thenReturn(java.util.Optional.of(source));
        when(jobs.start(any(), any(), any())).thenReturn(new AdminJob(
                "job", AdminJobType.SOURCE_TEST, AdminJobStatus.RUNNING, "{}", "Running",
                "admin", Instant.now(), null, null, null, 0, 0, "items", 0, null, null));

        service.test(7L, 0, 99, "admin");

        verify(jobs).start(AdminJobType.SOURCE_TEST,
                java.util.Map.of("source", "docs", "limit", "1", "previewChunks", "20"),
                "admin");
    }
}
