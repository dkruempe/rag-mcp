package io.github.dkruempe.kb.ingest.preflight;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.domain.norm.NormBlock;
import io.github.dkruempe.kb.domain.norm.NormDoc;
import io.github.dkruempe.kb.domain.norm.NormSection;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.MalformedDocumentException;
import io.github.dkruempe.kb.ingest.RawDocument;
import io.github.dkruempe.kb.ingest.SourceConfig;
import io.github.dkruempe.kb.ingest.SourceConfigCodec;
import io.github.dkruempe.kb.ingest.chunk.StructureAwareChunker;
import io.github.dkruempe.kb.ingest.connector.ConnectorException;
import io.github.dkruempe.kb.ingest.connector.ConnectorRegistry;
import io.github.dkruempe.kb.ingest.connector.Discovery;
import io.github.dkruempe.kb.ingest.connector.SourceConnector;
import io.github.dkruempe.kb.ingest.fetch.BlobStore;
import io.github.dkruempe.kb.ingest.parse.DocumentParser;
import io.github.dkruempe.kb.ingest.parse.ParserRegistry;
import io.github.dkruempe.kb.store.ChunkRepository;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.SectionRepository;
import io.github.dkruempe.kb.store.SourceRepository;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

class PreflightServiceTest {

    private final SourceRepository sources = mock(SourceRepository.class);
    private final BlobStore blobs = mock(BlobStore.class);
    private final DocumentRepository documents = mock(DocumentRepository.class);
    private final SectionRepository sections = mock(SectionRepository.class);
    private final ChunkRepository chunks = mock(ChunkRepository.class);
    private final SourceRecord source = new SourceRecord(7L, SourceKind.HTML_DIR, "demo",
            "file:///docs", "TEST", "{}", true, null);

    @Test
    void countsDocumentsAndEnforcesTheCandidateLimit() {
        when(sources.findByName("demo")).thenReturn(Optional.of(source));
        FakeConnector connector = new FakeConnector(List.of(
                candidate("a.html", "Alpha"),
                candidate("b.html", "Beta"),
                candidate("c.html", "Gamma")));
        connector.put("a.html", body("a.html", 5));
        connector.put("b.html", body("b.html", 5));
        connector.put("c.html", body("c.html", 5));

        PreflightReport report = service(connector).inspect("demo", 2, 1);

        assertThat(report.limit()).isEqualTo(2);
        assertThat(report.previewChunks()).isEqualTo(1);
        assertThat(report.sources()).hasSize(1);
        PreflightReport.SourcePreflight sourceReport = report.sources().get(0);
        assertThat(sourceReport.name()).isEqualTo("demo");
        assertThat(sourceReport.kind()).isEqualTo(SourceKind.HTML_DIR);
        assertThat(sourceReport.candidatesDiscovered()).isEqualTo(3);
        assertThat(sourceReport.candidatesInspected()).isEqualTo(2);
        assertThat(sourceReport.ok()).isEqualTo(2);
        assertThat(sourceReport.errors()).isZero();
        assertThat(sourceReport.chunks()).isEqualTo(4);
        assertThat(sourceReport.sections()).isEqualTo(4);
        assertThat(sourceReport.documents()).extracting(PreflightReport.DocumentPreflight::externalId)
                .containsExactly("a.html", "b.html");
        assertThat(sourceReport.documents()).allSatisfy(document -> {
            assertThat(document.ok()).isTrue();
            assertThat(document.chunks()).isEqualTo(2);
            assertThat(document.sections()).isEqualTo(2);
            assertThat(document.tokens()).isPositive();
            assertThat(document.previews()).hasSize(1);
            PreflightReport.ChunkPreview preview = document.previews().get(0);
            assertThat(preview.text()).doesNotContain("\n").hasSizeLessThanOrEqualTo(200);
            assertThat(preview.headingPath()).doesNotContain("\n").hasSizeLessThanOrEqualTo(120);
            assertThat(preview.lineStart()).isPositive();
            assertThat(preview.lineEnd()).isGreaterThanOrEqualTo(preview.lineStart());
        });
        assertThat(report.candidatesInspected()).isEqualTo(2);

        assertThat(connector.twoArgFetches).isEqualTo(2);
        assertThat(connector.threeArgFetches).isZero();
        verifyNoInteractions(blobs, documents, sections, chunks);
        verify(sources, never()).upsert(any());
        verify(sources, never()).touchSync(anyLong(), any());
    }

    @Test
    void aBrokenDocumentDoesNotAbortTheRun() {
        when(sources.findByName("demo")).thenReturn(Optional.of(source));
        FakeConnector connector = new FakeConnector(List.of(
                candidate("ok.html", "Good"),
                candidate("fetch-fail.html", "Broken fetch"),
                candidate("parse-fail.html", "Broken parse")));
        connector.put("ok.html", body("ok.html", 5));
        connector.put("parse-fail.html", body("parse-fail.html", 5));
        connector.failFetch("fetch-fail.html");

        PreflightReport report = service(connector).inspect("demo", 5, 0);

        PreflightReport.SourcePreflight sourceReport = report.sources().get(0);
        assertThat(sourceReport.candidatesInspected()).isEqualTo(3);
        assertThat(sourceReport.ok()).isEqualTo(1);
        assertThat(sourceReport.errors()).isEqualTo(2);
        assertThat(sourceReport.chunks()).isEqualTo(2);
        assertThat(sourceReport.documents()).hasSize(3);
        assertThat(sourceReport.documents()).extracting(PreflightReport.DocumentPreflight::ok)
                .containsExactly(true, false, false);
        assertThat(sourceReport.documents().get(1).error()).startsWith("fetch failed:");
        assertThat(sourceReport.documents().get(2).error()).startsWith("parse failed:");
        assertThat(sourceReport.documents().get(1).title()).isEqualTo("Broken fetch");
        assertThat(report.documentsOk()).isEqualTo(1);
        assertThat(report.documentsErrors()).isEqualTo(2);
    }

    @Test
    void unknownSourceIsClearAndDoesNotDiscoverAnything() {
        when(sources.findByName("missing")).thenReturn(Optional.empty());
        FakeConnector connector = new FakeConnector(List.of());

        assertThatThrownBy(() -> service(connector).inspect("missing", 5, 3))
                .isInstanceOf(PreflightSourceException.class)
                .hasMessageContaining("Unknown source 'missing'");
        assertThat(connector.discoveries).isZero();
    }

    @Test
    void disabledSourceIsClear() {
        SourceRecord disabled = new SourceRecord(7L, SourceKind.HTML_DIR, "demo",
                "file:///docs", "TEST", "{}", false, null);
        when(sources.findByName("demo")).thenReturn(Optional.of(disabled));
        FakeConnector connector = new FakeConnector(List.of());

        assertThatThrownBy(() -> service(connector).inspect("demo", 5, 3))
                .isInstanceOf(PreflightSourceException.class)
                .hasMessageContaining("disabled");
        assertThat(connector.discoveries).isZero();
    }

    @Test
    void noEnabledSourcesIsClear() {
        when(sources.findEnabled()).thenReturn(List.of());
        FakeConnector connector = new FakeConnector(List.of());

        assertThatThrownBy(() -> service(connector).inspect(" ", 5, 3))
                .isInstanceOf(PreflightSourceException.class)
                .hasMessageContaining("No enabled sources");
        assertThat(connector.discoveries).isZero();
    }

    @Test
    void limitsAndPreviewCountsAreClamped() {
        when(sources.findByName("demo")).thenReturn(Optional.of(source));
        FakeConnector connector = new FakeConnector(List.of(
                candidate("a.html", "Alpha"), candidate("b.html", "Beta")));
        connector.put("a.html", body("a.html", 5));
        connector.put("b.html", body("b.html", 5));

        PreflightReport report = service(connector).inspect("demo", 0, 99);

        assertThat(report.limit()).isEqualTo(1);
        assertThat(report.previewChunks()).isEqualTo(20);
        assertThat(report.sources().get(0).candidatesInspected()).isEqualTo(1);
        assertThat(report.sources().get(0).documents().get(0).previews()).hasSize(2);
    }

    @Test
    void blankSourceInspectsEveryEnabledSource() {
        SourceRecord second = new SourceRecord(8L, SourceKind.HTML_DIR, "second",
                "file:///other", "TEST", "{}", true, null);
        when(sources.findEnabled()).thenReturn(List.of(source, second));
        FakeConnector connector = new FakeConnector(List.of(candidate("a.html", "Alpha")));
        connector.put("a.html", body("a.html", 5));

        PreflightReport report = service(connector).inspect(null, 5, 0);

        assertThat(report.sources()).extracting(PreflightReport.SourcePreflight::name)
                .containsExactly("demo", "second");
        assertThat(connector.discoveries).isEqualTo(2);
    }

    private PreflightService service(SourceConnector connector) {
        ParserRegistry parsers = new ParserRegistry(List.of(new SimpleParser()));
        return new PreflightService(sources, new ConnectorRegistry(List.of(connector)), parsers,
                new StructureAwareChunker(null), new SourceConfigCodec(new ObjectMapper()));
    }

    private static IngestCandidate candidate(String externalId, String title) {
        return new IngestCandidate(externalId, "file:///docs/" + externalId, title, "demo",
                null, "en", "text/plain");
    }

    private static RawDocument body(String externalId, int repeat) {
        String text = ("This is a sentence with enough words for a deterministic chunk. "
                + "Line two follows here.\n").repeat(repeat);
        return new RawDocument(text.getBytes(StandardCharsets.UTF_8), "text/plain",
                "file:///docs/" + externalId);
    }

    private static final class SimpleParser implements DocumentParser {

        @Override
        public boolean supports(String mime, String uri) {
            return true;
        }

        @Override
        public NormDoc parse(RawDocument raw, IngestCandidate candidate, SourceConfig config) {
            if (candidate.externalId().contains("parse-fail")) {
                throw new MalformedDocumentException("cannot decode " + candidate.externalId());
            }
            String text = new String(raw.content(), StandardCharsets.UTF_8);
            return new NormDoc(candidate.externalId(), candidate.uri(), candidate.title(),
                    candidate.product(), candidate.productVersion(), candidate.lang(), "TEST",
                    raw.mime(), List.of(
                            new NormSection(1, "Alpha\nHeading", "alpha", null, null,
                                    List.of(new NormBlock.Prose(text))),
                            new NormSection(2, "Beta", "beta", null, null,
                                    List.of(new NormBlock.Prose("Second section text.")))));
        }
    }

    private static final class FakeConnector implements SourceConnector {

        private final List<IngestCandidate> candidates;
        private final Map<String, RawDocument> documents = new LinkedHashMap<>();
        private final Set<String> fetchFailures = new java.util.HashSet<>();
        private int discoveries;
        private int twoArgFetches;
        private int threeArgFetches;

        private FakeConnector(List<IngestCandidate> candidates) {
            this.candidates = candidates;
        }

        private void put(String externalId, RawDocument document) {
            documents.put(externalId, document);
        }

        private void failFetch(String externalId) {
            fetchFailures.add(externalId);
        }

        @Override
        public SourceKind kind() {
            return SourceKind.HTML_DIR;
        }

        @Override
        public Discovery discover(SourceRecord source) {
            discoveries++;
            return Discovery.complete(candidates);
        }

        @Override
        public RawDocument fetch(SourceRecord source, IngestCandidate candidate) {
            twoArgFetches++;
            if (fetchFailures.contains(candidate.externalId())) {
                throw new ConnectorException("HTTP 500 for " + candidate.externalId());
            }
            return documents.get(candidate.externalId());
        }

        @Override
        public RawDocument fetch(SourceRecord source, IngestCandidate candidate,
                DocumentRecord previous) {
            threeArgFetches++;
            throw new AssertionError("preflight must use the unconditional fetch overload");
        }
    }
}
