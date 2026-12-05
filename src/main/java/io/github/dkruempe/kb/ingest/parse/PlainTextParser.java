package io.github.dkruempe.kb.ingest.parse;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import io.github.dkruempe.kb.domain.norm.NormBlock;
import io.github.dkruempe.kb.domain.norm.NormDoc;
import io.github.dkruempe.kb.domain.norm.NormSection;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.RawDocument;
import io.github.dkruempe.kb.ingest.SourceConfig;
import org.springframework.stereotype.Component;

/**
 * Plain text ({@code .txt}, {@code .log}, or any configured MIME
 * {@code text/plain}). Paragraphs are split on blank lines; no markup is
 * interpreted, so a line starting with {@code #} stays a comment and does not
 * become a heading. Configure it with
 * {@code kb.ingest.document-types: [{extensions: [".txt"], parser: "plain-text"}]}.
 */
@Component
public class PlainTextParser implements DocumentParser {

    @Override
    public boolean supports(String mime, String uri) {
        String normalized = mime == null ? "" : mime.toLowerCase(Locale.ROOT).split(";", 2)[0].strip();
        if ("text/plain".equals(normalized)) {
            return true;
        }
        String lowerUri = uri == null ? "" : uri.toLowerCase(Locale.ROOT);
        return lowerUri.endsWith(".txt") || lowerUri.endsWith(".log")
                || lowerUri.endsWith(".text");
    }

    @Override
    public NormDoc parse(RawDocument raw, IngestCandidate candidate, SourceConfig config) {
        String text = new String(raw.content(), StandardCharsets.UTF_8)
                .replace("\r\n", "\n").replace('\r', '\n');
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        List<String> paragraphs = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String line : text.split("\n", -1)) {
            if (line.isBlank()) {
                addParagraph(paragraphs, current);
            } else {
                if (!current.isEmpty()) {
                    current.append('\n');
                }
                current.append(line.stripTrailing());
            }
        }
        addParagraph(paragraphs, current);
        if (paragraphs.isEmpty()) {
            throw new EmptyDocumentException("Plain text document contains no content: "
                    + (candidate == null ? "unknown" : candidate.externalId()));
        }
        String title = title(candidate, paragraphs.get(0));
        List<NormBlock> blocks = paragraphs.stream()
                .map(paragraph -> (NormBlock) new NormBlock.Prose(paragraph))
                .toList();
        return new NormDoc(
                candidate == null ? null : candidate.externalId(),
                candidate != null && candidate.uri() != null ? candidate.uri() : raw.uri(),
                title,
                firstNonBlank(config == null ? null : config.product(),
                        candidate == null ? null : candidate.product()),
                firstNonBlank(config == null ? null : config.version(),
                        candidate == null ? null : candidate.productVersion()),
                firstNonBlank(config == null ? null : config.lang(),
                        candidate == null ? null : candidate.lang()),
                null,
                "text/plain",
                List.of(new NormSection(1, title, null, null, null, blocks)));
    }

    private static void addParagraph(List<String> paragraphs, StringBuilder current) {
        if (!current.isEmpty()) {
            paragraphs.add(current.toString());
            current.setLength(0);
        }
    }

    private static String title(IngestCandidate candidate, String firstParagraph) {
        if (candidate != null && candidate.title() != null && !candidate.title().isBlank()) {
            return candidate.title().strip();
        }
        String firstLine = firstParagraph.lines().findFirst().orElse("").strip();
        if (firstLine.isEmpty()) {
            return "Untitled";
        }
        return firstLine.length() > 120 ? firstLine.substring(0, 120) : firstLine;
    }

    private static String firstNonBlank(String preferred, String fallback) {
        return preferred != null && !preferred.isBlank() ? preferred : fallback;
    }
}
