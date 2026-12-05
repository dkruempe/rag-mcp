package io.github.dkruempe.kb.ingest;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The single extension-to-MIME table for file-based sources.
 *
 * <p>Adding a document type is two steps: register its extension and MIME here,
 * then provide a {@code DocumentParser} bean that {@code supports} the URI or
 * MIME. Directory and Git sources pick it up automatically.</p>
 */
public final class DocumentTypes {

    private static final Map<String, String> MIME_BY_EXTENSION = Map.ofEntries(
            Map.entry(".adoc", "text/asciidoc"),
            Map.entry(".asciidoc", "text/asciidoc"),
            Map.entry(".ad", "text/asciidoc"),
            Map.entry(".md", "text/markdown"),
            Map.entry(".markdown", "text/markdown"),
            Map.entry(".html", "text/html"),
            Map.entry(".htm", "text/html"),
            Map.entry(".pdf", "application/pdf"));

    private DocumentTypes() {
    }

    /** Immutable extension-to-MIME map; keys include the leading dot. */
    public static Map<String, String> mimeByExtension() {
        return MIME_BY_EXTENSION;
    }

    /** Extensions (with the leading dot) that file-based sources discover. */
    public static Set<String> extensions() {
        return MIME_BY_EXTENSION.keySet();
    }

    /** MIME type for a file name, or empty when the type is not supported. */
    public static Optional<String> mimeFor(String fileName) {
        if (fileName == null) {
            return Optional.empty();
        }
        String name = fileName.toLowerCase(Locale.ROOT);
        for (Map.Entry<String, String> entry : MIME_BY_EXTENSION.entrySet()) {
            if (name.endsWith(entry.getKey())) {
                return Optional.of(entry.getValue());
            }
        }
        return Optional.empty();
    }
}
