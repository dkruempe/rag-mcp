package io.github.dkruempe.kb.ingest.connector;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import io.github.dkruempe.kb.domain.SourceKind;
import org.springframework.stereotype.Component;

@Component
public class ConnectorRegistry {

    private final Map<SourceKind, SourceConnector> connectors = new EnumMap<>(SourceKind.class);

    public ConnectorRegistry(List<SourceConnector> connectors) {
        for (SourceConnector connector : connectors) {
            this.connectors.put(connector.kind(), connector);
        }
    }

    public SourceConnector connectorFor(SourceKind kind) {
        SourceConnector connector = connectors.get(kind);
        if (connector == null) {
            throw new ConnectorException("No connector registered for source kind " + kind);
        }
        return connector;
    }
}
