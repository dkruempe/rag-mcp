package io.github.dkruempe.kb.ingest.connector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.RawDocument;
import org.junit.jupiter.api.Test;

class ConnectorRegistryTest {

    @Test
    void returnsTheConnectorRegisteredForItsKind() {
        SourceConnector publicWeb = new SourceConnector() {
            @Override
            public SourceKind kind() {
                return SourceKind.PUBLIC_WEB;
            }

            @Override
            public Discovery discover(SourceRecord source) {
                return Discovery.complete(List.of());
            }

            @Override
            public RawDocument fetch(SourceRecord source, IngestCandidate candidate) {
                throw new UnsupportedOperationException("not used");
            }
        };
        ConnectorRegistry registry = new ConnectorRegistry(List.of(publicWeb));

        assertThat(registry.connectorFor(SourceKind.PUBLIC_WEB)).isSameAs(publicWeb);
    }

    @Test
    void unknownKindKeepsTheExistingMessage() {
        ConnectorRegistry registry = new ConnectorRegistry(List.of());

        assertThatThrownBy(() -> registry.connectorFor(SourceKind.CONFLUENCE))
                .isInstanceOf(ConnectorException.class)
                .hasMessage("No connector registered for source kind CONFLUENCE");
    }
}
