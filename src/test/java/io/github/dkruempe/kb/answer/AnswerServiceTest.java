package io.github.dkruempe.kb.answer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import io.github.dkruempe.kb.domain.ChunkKind;
import io.github.dkruempe.kb.domain.ChunkRecord;
import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.domain.SearchResult;
import io.github.dkruempe.kb.search.DocumentService;
import io.github.dkruempe.kb.search.SearchService;
import org.junit.jupiter.api.Test;

class AnswerServiceTest {

    @Test
    void aVerifiedAnswerIsReturnedWithItsCitations() {
        SearchService search = mock(SearchService.class);
        DocumentService documents = mock(DocumentService.class);
        when(search.search(any())).thenReturn(searchResult());
        when(documents.readForTool(anyLong(), any(), anyLong(), any(), any(), anyInt(),
                anyBoolean())).thenReturn(Optional.of(documentRead()));
        AnswerProvider provider = mock(AnswerProvider.class);
        when(provider.available()).thenReturn(true);
        when(provider.id()).thenReturn("test");
        when(provider.generate(any())).thenReturn(new AnswerDraft("The maximum length is 255 bytes [42:L42-L58]."));

        AnswerResult result = new AnswerService(search, documents, provider, "test-model")
                .answer("What is the maximum length?", 5, null);

        assertThat(result.answerable()).isTrue();
        assertThat(result.citations()).containsExactly("[42:L42-L58]");
        assertThat(result.verification().passed()).isTrue();
    }

    @Test
    void anInventedNumberFailsVerificationAndBecomesAnAbstention() {
        SearchService search = mock(SearchService.class);
        DocumentService documents = mock(DocumentService.class);
        when(search.search(any())).thenReturn(searchResult());
        when(documents.readForTool(anyLong(), any(), anyLong(), any(), any(), anyInt(),
                anyBoolean())).thenReturn(Optional.of(documentRead()));
        AnswerProvider provider = mock(AnswerProvider.class);
        when(provider.available()).thenReturn(true);
        when(provider.id()).thenReturn("test");
        when(provider.generate(any())).thenReturn(new AnswerDraft("The maximum length is 32767 bytes [42:L42-L58]."));

        AnswerResult result = new AnswerService(search, documents, provider, "test-model")
                .answer("What is the maximum length?", 5, null);

        assertThat(result.answerable()).isFalse();
        assertThat(result.insufficient()).isTrue();
        assertThat(result.verification().passed()).isFalse();
    }

    @Test
    void anUnanswerableVerdictAbstainsWithoutCallingTheProvider() {
        SearchService search = mock(SearchService.class);
        DocumentService documents = mock(DocumentService.class);
        when(search.search(any())).thenReturn(searchResult(false, "low_coverage"));
        when(documents.readForTool(anyLong(), any(), anyLong(), any(), any(), anyInt(),
                anyBoolean())).thenReturn(Optional.of(documentRead()));
        AnswerProvider provider = mock(AnswerProvider.class);
        when(provider.available()).thenReturn(true);
        when(provider.id()).thenReturn("test");

        AnswerResult result = new AnswerService(search, documents, provider, "test-model")
                .answer("What is the maximum length?", 5, null);

        assertThat(result.answerable()).isFalse();
        assertThat(result.insufficient()).isTrue();
        assertThat(result.evidence()).isNotEmpty();
        org.mockito.Mockito.verify(provider, org.mockito.Mockito.never()).generate(any());
    }

    @Test
    void noEvidenceAbstainsWithoutCallingTheProvider() {
        SearchService search = mock(SearchService.class);
        DocumentService documents = mock(DocumentService.class);
        when(search.search(any())).thenReturn(new SearchResult(
                "q", "q", List.of(), 0, 0, false, 0, "auto",
                Instant.parse("2026-12-14T00:00:00Z")));
        AnswerProvider provider = mock(AnswerProvider.class);
        when(provider.available()).thenReturn(true);
        when(provider.id()).thenReturn("test");

        AnswerResult result = new AnswerService(search, documents, provider, "m")
                .answer("unanswerable", 5, null);

        assertThat(result.insufficient()).isTrue();
        assertThat(result.evidence()).isEmpty();
        org.mockito.Mockito.verify(provider, org.mockito.Mockito.never()).generate(any());
    }

    @Test
    void anUnavailableProviderIsNeverReportedAsReady() {
        AnswerService service = new AnswerService(mock(SearchService.class),
                mock(DocumentService.class), null, "");
        assertThat(service.available()).isFalse();
        assertThat(service.providerId()).isEqualTo("none");
    }

    private static SearchResult searchResult() {
        return searchResult(true, "confident");
    }

    private static SearchResult searchResult(boolean answerable, String reason) {
        SearchHit hit = new SearchHit(7L, 42L, "Manual", "uri", "db2-luw", "11.5",
                "PDF_DIR", "IBM_COPYRIGHT", "en", "Db2 > Limits", 1.0, "snippet", 42, 58);
        return new SearchResult("What is the maximum length?", "q", List.of(hit), 1, 1,
                false, 0, "hybrid", Instant.parse("2026-12-14T00:00:00Z"), 1, 0.9, answerable,
                reason, "v1", false, 0.0, "v1", null,
                answerable ? "answerable" : "unanswerable", "db2-luw", "11.5");
    }

    private static DocumentService.DocumentRead documentRead() {
        DocumentRecord document = new DocumentRecord(42L, 1L, "manual.pdf",
                "https://example.test/manual.pdf", "Manual", "db2-luw", "11.5", "en",
                "application/pdf", "IBM_COPYRIGHT", "hash", null, null, "ab/cdef", 1L,
                DocumentStatus.ACTIVE, Instant.parse("2026-12-14T00:00:00Z"),
                Instant.parse("2026-12-14T00:00:00Z"));
        ChunkRecord chunk = new ChunkRecord(7L, 42L, null, 0,
                "The maximum length is 255 bytes for a key.", 12, "chunk-hash",
                ChunkKind.PROSE, 42, 58);
        return new DocumentService.DocumentRead(document, List.of(), false, null, 0, 1, 1,
                chunk, List.of());
    }
}
