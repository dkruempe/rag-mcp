package io.github.dkruempe.kb.ingest.connector;

import java.util.Set;

import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.ingest.SourceConfigCodec;
import org.springframework.stereotype.Component;

@Component
public class PdfDirectoryConnector extends AbstractDirectoryConnector {

    public PdfDirectoryConnector(SourceConfigCodec configCodec) {
        super(configCodec);
    }

    @Override
    public SourceKind kind() {
        return SourceKind.PDF_DIR;
    }

    @Override
    protected Set<String> extensions() {
        return Set.of(".pdf");
    }

    @Override
    protected String mimeType() {
        return "application/pdf";
    }
}
