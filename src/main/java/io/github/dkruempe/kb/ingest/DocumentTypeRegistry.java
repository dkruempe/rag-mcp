package io.github.dkruempe.kb.ingest;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import io.github.dkruempe.kb.config.KbProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Effective extension-to-MIME table: the built-in {@link DocumentTypes} entries
 * plus the optional {@code kb.ingest.document-types} configuration. Directory
 * and Git connectors ask this registry, so a new text format needs no Java
 * change when a built-in parser can read it.
 */
@Component
public class DocumentTypeRegistry {

    /** Parser names accepted in {@code parser:} for operators who think in formats. */
    private static final Map<String, String> PARSER_MIME = Map.of(
            "plain-text", "text/plain",
            "text", "text/plain",
            "markdown", "text/markdown",
            "html", "text/html",
            "asciidoc", "text/asciidoc",
            "pdf", "application/pdf");

    private final Map<String, String> mimeByExtension;

    @Autowired
    public DocumentTypeRegistry(KbProperties properties) {
        Map<String, String> configured = new LinkedHashMap<>(DocumentTypes.mimeByExtension());
        if (properties != null && properties.getIngest() != null) {
            for (KbProperties.DocumentType type : properties.getIngest().getDocumentTypes()) {
                String mime = resolveMime(type);
                for (String extension : type.getExtensions()) {
                    configured.put(normalizeExtension(extension), mime);
                }
            }
        }
        this.mimeByExtension = Map.copyOf(configured);
    }

    public DocumentTypeRegistry() {
        this(new KbProperties());
    }

    private static String resolveMime(KbProperties.DocumentType type) {
        String mime = type.getMime();
        if (mime != null && !mime.isBlank()) {
            return mime.strip().toLowerCase(Locale.ROOT);
        }
        String parser = type.getParser();
        if (parser != null && !parser.isBlank()) {
            String resolved = PARSER_MIME.get(parser.strip().toLowerCase(Locale.ROOT));
            if (resolved == null) {
                throw new IllegalArgumentException(
                        "kb.ingest.document-types: unknown parser '" + parser
                                + "'; use one of " + PARSER_MIME.keySet() + " or set mime");
            }
            return resolved;
        }
        throw new IllegalArgumentException(
                "kb.ingest.document-types: an entry needs extensions plus mime or parser");
    }

    private static String normalizeExtension(String extension) {
        if (extension == null || extension.isBlank()) {
            throw new IllegalArgumentException(
                    "kb.ingest.document-types: extensions must not be blank");
        }
        String normalized = extension.strip().toLowerCase(Locale.ROOT);
        return normalized.startsWith(".") ? normalized : "." + normalized;
    }

    public Map<String, String> mimeByExtension() {
        return mimeByExtension;
    }

    public Set<String> extensions() {
        return mimeByExtension.keySet();
    }

    public Optional<String> mimeFor(String fileName) {
        if (fileName == null) {
            return Optional.empty();
        }
        String name = fileName.toLowerCase(Locale.ROOT);
        for (Map.Entry<String, String> entry : mimeByExtension.entrySet()) {
            if (name.endsWith(entry.getKey())) {
                return Optional.of(entry.getValue());
            }
        }
        return Optional.empty();
    }
}
