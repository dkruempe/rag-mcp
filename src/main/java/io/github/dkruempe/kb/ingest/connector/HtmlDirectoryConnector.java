package io.github.dkruempe.kb.ingest.connector;

import java.util.Set;

import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.ingest.SourceConfigCodec;
import org.springframework.stereotype.Component;

@Component
public class HtmlDirectoryConnector extends AbstractDirectoryConnector {

    public HtmlDirectoryConnector(SourceConfigCodec configCodec) {
        super(configCodec);
    }

    @Override
    public SourceKind kind() {
        return SourceKind.HTML_DIR;
    }

    @Override
    protected Set<String> extensions() {
        return Set.of(".html", ".htm");
    }

    @Override
    protected String mimeType() {
        return "text/html";
    }
}
