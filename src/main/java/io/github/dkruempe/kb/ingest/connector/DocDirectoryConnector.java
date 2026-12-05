package io.github.dkruempe.kb.ingest.connector;

import java.nio.file.Path;
import java.util.Set;

import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.ingest.DocumentTypes;
import io.github.dkruempe.kb.ingest.SourceConfigCodec;
import org.springframework.stereotype.Component;

/**
 * Directory source for mixed document folders: every file whose type has a
 * parser is ingested, and the MIME type is derived from the extension so that
 * {@code ParserRegistry} picks the right parser.
 *
 * <p>This is the generic entry point for "drop a folder of docs in". Adding a
 * new document type means adding a {@code DocumentParser} bean and its
 * extension here — no other wiring.</p>
 */
@Component
public class DocDirectoryConnector extends AbstractDirectoryConnector {


    public DocDirectoryConnector(SourceConfigCodec configCodec) {
        super(configCodec);
    }

    @Override
    public SourceKind kind() {
        return SourceKind.DOC_DIR;
    }

    @Override
    protected Set<String> extensions() {
        return DocumentTypes.extensions();
    }

    /** Only used as a fallback; every supported file gets its MIME below. */
    @Override
    protected String mimeType() {
        return "application/octet-stream";
    }

    @Override
    protected String mimeType(Path file) {
        return DocumentTypes.mimeFor(file.getFileName().toString())
                .orElse("application/octet-stream");
    }
}
