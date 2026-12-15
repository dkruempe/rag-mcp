package io.github.dkruempe.kb.eval;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import java.util.stream.Collectors;

import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.SourceRepository;

/**
 * Resolves the expected documents of a gold question against Derby. The eval
 * runner and the MCP write path share this class so target validation cannot
 * drift from the retrieval semantics.
 *
 * <p>The default ({@code requireUnique=false}) keeps the runner's behaviour:
 * a title regex may select several documents. The MCP write path passes
 * {@code requireUnique=true} so a new question is rejected unless it points at
 * exactly one active document.
 */
public final class EvalTargetResolver {

    private final SourceRepository sources;
    private final DocumentRepository documents;

    public EvalTargetResolver(SourceRepository sources, DocumentRepository documents) {
        this.sources = sources;
        this.documents = documents;
    }

    /**
     * Expected document ids for a question.
     *
     * @param docIds resolved active document ids; empty when invalid
     * @param reason human-readable explanation when invalid; null when valid
     */
    public record Resolution(Set<Long> docIds, String reason) {

        public static Resolution valid(Set<Long> docIds) {
            return new Resolution(docIds, null);
        }

        public static Resolution invalid(String reason) {
            return new Resolution(Set.of(), reason);
        }

        public boolean valid() {
            return reason == null;
        }
    }

    public Resolution resolve(EvalQuestion question, boolean requireUnique) {
        Optional<SourceRecord> source = sources.findByName(question.source());
        if (source.isEmpty()) {
            return Resolution.invalid("unknown source '" + question.source() + "'");
        }
        if (question.externalId() != null) {
            return resolveExternalId(question, source.get());
        }
        return resolveTitleRegex(question, source.get(), requireUnique);
    }

    private Resolution resolveExternalId(EvalQuestion question, SourceRecord source) {
        Optional<DocumentRecord> document = documents.findBySourceAndExternalId(
                source.id(), question.externalId());
        if (document.isEmpty()) {
            return resolveBySuffix(question, source);
        }
        if (document.get().status() != DocumentStatus.ACTIVE) {
            return Resolution.invalid("expected document is " + document.get().status()
                    + ": " + question.externalId());
        }
        return Resolution.valid(Set.of(document.get().id()));
    }

    private Resolution resolveTitleRegex(EvalQuestion question, SourceRecord source,
            boolean requireUnique) {
        Pattern pattern;
        try {
            pattern = Pattern.compile(question.titleRegex(),
                    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        } catch (PatternSyntaxException e) {
            return Resolution.invalid("invalid title_regex: " + e.getDescription());
        }
        Set<Long> ids = documents.findActiveBySource(source.id()).stream()
                .filter(document -> document.title() != null
                        && pattern.matcher(document.title()).find())
                .map(DocumentRecord::id)
                .collect(Collectors.toUnmodifiableSet());
        if (ids.isEmpty()) {
            return Resolution.invalid("title_regex matched no active document in source '"
                    + question.source() + "': " + question.titleRegex());
        }
        if (requireUnique && ids.size() > 1) {
            return Resolution.invalid("ambiguous title_regex in source '" + question.source()
                    + "': " + question.titleRegex() + " matches " + ids.size()
                    + " active documents");
        }
        return Resolution.valid(ids);
    }

    /**
     * The stored external id of a Git source is repository-relative, so it
     * contains the configured {@code subdir}. Gold sets should not depend on
     * that layout: if the exact id is missing, accept a unique path-suffix
     * match. Ambiguous suffixes are reported instead of guessed.
     */
    private Resolution resolveBySuffix(EvalQuestion question, SourceRecord source) {
        String suffix = normalizePath(question.externalId());
        List<DocumentRecord> matches = documents.findActiveBySource(source.id()).stream()
                .filter(document -> pathMatches(document.externalId(), suffix))
                .toList();
        if (matches.isEmpty()) {
            return Resolution.invalid("external_id not found in source '"
                    + question.source() + "': " + question.externalId());
        }
        if (matches.size() > 1) {
            return Resolution.invalid("ambiguous external_id suffix in source '"
                    + question.source() + "': " + question.externalId()
                    + " matches " + matches.size() + " documents");
        }
        return Resolution.valid(Set.of(matches.get(0).id()));
    }

    static boolean pathMatches(String storedId, String suffix) {
        if (storedId == null || suffix.isEmpty()) {
            return false;
        }
        String stored = normalizePath(storedId);
        return stored.equals(suffix) || stored.endsWith("/" + suffix);
    }

    static String normalizePath(String value) {
        if (value == null) {
            return "";
        }
        String normalized = value.replace('\\', '/').strip();
        while (normalized.startsWith("./")) {
            normalized = normalized.substring(2);
        }
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        return normalized;
    }
}
