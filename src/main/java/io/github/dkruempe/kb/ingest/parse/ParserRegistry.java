package io.github.dkruempe.kb.ingest.parse;

import java.util.List;

import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.RawDocument;
import org.springframework.stereotype.Component;

@Component
public class ParserRegistry {

    private final List<DocumentParser> parsers;

    public ParserRegistry(List<DocumentParser> parsers) {
        this.parsers = List.copyOf(parsers);
    }

    public DocumentParser forDocument(RawDocument raw, IngestCandidate candidate) {
        for (DocumentParser parser : parsers) {
            if (parser.supports(raw.mime(), raw.uri())) {
                return parser;
            }
        }
        throw new UnsupportedOperationException("No parser for mime=" + raw.mime() + ", uri=" + raw.uri());
    }
}
