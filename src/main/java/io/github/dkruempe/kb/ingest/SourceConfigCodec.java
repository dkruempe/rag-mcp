package io.github.dkruempe.kb.ingest;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

@Component
public class SourceConfigCodec {

    private final ObjectMapper objectMapper;

    public SourceConfigCodec(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public SourceConfig parse(String json) {
        if (json == null || json.isBlank()) {
            return SourceConfig.defaults();
        }
        try {
            SourceConfig config = objectMapper.readValue(json, SourceConfig.class);
            return config == null ? SourceConfig.defaults() : config;
        } catch (JacksonException e) {
            throw new IllegalArgumentException("Invalid source.config_json: " + e.getOriginalMessage(), e);
        }
    }
}
