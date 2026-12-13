package io.github.dkruempe.kb.eval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.SourceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class EvalTargetResolverTest {

    private SourceRepository sources;
    private DocumentRepository documents;
    private EvalTargetResolver resolver;

    private final SourceRecord source = new SourceRecord(
            1L, SourceKind.GIT_REPO, "docs", null, "APACHE2", "{}", true, null);

    @BeforeEach
    void setUp() {
        sources = mock(SourceRepository.class);
        documents = mock(DocumentRepository.class);
        resolver = new EvalTargetResolver(sources, documents);
        when(sources.findByName("docs")).thenReturn(Optional.of(source));
    }

    @Test
    void resolvesExactExternalId() {
        when(documents.findBySourceAndExternalId(1L, "a.adoc"))
                .thenReturn(Optional.of(document(10L, "a.adoc", "A", DocumentStatus.ACTIVE)));

        EvalTargetResolver.Resolution resolution = resolver.resolve(
                question("docs", "a.adoc", null), true);

        assertThat(resolution.valid()).isTrue();
        assertThat(resolution.docIds()).containsExactly(10L);
        assertThat(resolution.reason()).isNull();
    }

    @Test
    void rejectsInactiveExactDocument() {
        when(documents.findBySourceAndExternalId(1L, "a.adoc"))
                .thenReturn(Optional.of(document(10L, "a.adoc", "A", DocumentStatus.PENDING)));

        EvalTargetResolver.Resolution resolution = resolver.resolve(
                question("docs", "a.adoc", null), true);

        assertThat(resolution.valid()).isFalse();
        assertThat(resolution.reason()).contains("PENDING", "a.adoc");
    }

    @Test
    void resolvesUniquePathSuffix() {
        when(documents.findBySourceAndExternalId(1L, "features/a.adoc"))
                .thenReturn(Optional.empty());
        when(documents.findActiveBySource(1L)).thenReturn(List.of(
                document(20L, "documentation/pages/features/a.adoc", "A", DocumentStatus.ACTIVE),
                document(21L, "documentation/pages/other.adoc", "Other", DocumentStatus.ACTIVE)));

        EvalTargetResolver.Resolution resolution = resolver.resolve(
                question("docs", "features/a.adoc", null), true);

        assertThat(resolution.valid()).isTrue();
        assertThat(resolution.docIds()).containsExactly(20L);
    }

    @Test
    void rejectsAmbiguousPathSuffix() {
        when(documents.findBySourceAndExternalId(1L, "a.adoc")).thenReturn(Optional.empty());
        when(documents.findActiveBySource(1L)).thenReturn(List.of(
                document(20L, "pages/one/a.adoc", "One", DocumentStatus.ACTIVE),
                document(21L, "pages/two/a.adoc", "Two", DocumentStatus.ACTIVE)));

        EvalTargetResolver.Resolution resolution = resolver.resolve(
                question("docs", "a.adoc", null), false);

        assertThat(resolution.valid()).isFalse();
        assertThat(resolution.reason()).contains("ambiguous", "2 documents");
    }

    @Test
    void resolvesUniqueTitleRegex() {
        when(documents.findActiveBySource(1L)).thenReturn(List.of(
                document(10L, "a.adoc", "Locking Manual", DocumentStatus.ACTIVE),
                document(11L, "b.adoc", "Other Manual", DocumentStatus.ACTIVE)));

        EvalTargetResolver.Resolution resolution = resolver.resolve(
                question("docs", null, "Locking.*"), true);

        assertThat(resolution.valid()).isTrue();
        assertThat(resolution.docIds()).containsExactly(10L);
    }

    @Test
    void keepsMultiMatchTitleBehaviourWithoutRequireUnique() {
        when(documents.findActiveBySource(1L)).thenReturn(List.of(
                document(10L, "a.adoc", "Locking Manual", DocumentStatus.ACTIVE),
                document(11L, "b.adoc", "Locking Guide", DocumentStatus.ACTIVE)));

        EvalTargetResolver.Resolution resolution = resolver.resolve(
                question("docs", null, "Locking.*"), false);

        assertThat(resolution.valid()).isTrue();
        assertThat(resolution.docIds()).containsExactlyInAnyOrder(10L, 11L);
    }

    @Test
    void requireUniqueRejectsMultiMatchTitle() {
        when(documents.findActiveBySource(1L)).thenReturn(List.of(
                document(10L, "a.adoc", "Locking Manual", DocumentStatus.ACTIVE),
                document(11L, "b.adoc", "Locking Guide", DocumentStatus.ACTIVE)));

        EvalTargetResolver.Resolution resolution = resolver.resolve(
                question("docs", null, "Locking.*"), true);

        assertThat(resolution.valid()).isFalse();
        assertThat(resolution.reason()).contains("ambiguous title_regex", "2 active documents");
    }

    @Test
    void rejectsTitleRegexWithoutMatches() {
        when(documents.findActiveBySource(1L)).thenReturn(List.of(
                document(10L, "a.adoc", "Locking Manual", DocumentStatus.ACTIVE)));

        EvalTargetResolver.Resolution resolution = resolver.resolve(
                question("docs", null, "Missing.*"), true);

        assertThat(resolution.valid()).isFalse();
        assertThat(resolution.reason()).contains("matched no active document");
    }

    @Test
    void rejectsInvalidTitleRegex() {
        EvalTargetResolver.Resolution resolution = resolver.resolve(
                question("docs", null, "[unterminated"), true);

        assertThat(resolution.valid()).isFalse();
        assertThat(resolution.reason()).contains("invalid title_regex");
    }

    @Test
    void rejectsUnknownSource() {
        EvalTargetResolver.Resolution resolution = resolver.resolve(
                question("missing", "a.adoc", null), true);

        assertThat(resolution.valid()).isFalse();
        assertThat(resolution.reason()).contains("unknown source", "missing");
    }

    private static EvalQuestion question(String source, String externalId, String titleRegex) {
        return new EvalQuestion("q1", "What is it?", EvalQuestion.Category.NATURAL_EN, source,
                null, externalId, titleRegex, null, List.of());
    }

    private static DocumentRecord document(long id, String externalId, String title,
            DocumentStatus status) {
        return new DocumentRecord(id, 1L, externalId, "uri", title, "product", "1.0", "en",
                "text/asciidoc", "APACHE2", "hash", null, null, null, 1L, status,
                Instant.EPOCH, Instant.EPOCH);
    }
}
