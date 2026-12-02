package org.example.kb.ingest.connector;

import java.util.Set;

import org.example.kb.domain.SourceKind;
import org.example.kb.ingest.SourceConfigCodec;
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
