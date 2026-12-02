package io.github.dkruempe.kb.ingest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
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
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Invalid source.config_json: " + e.getOriginalMessage(), e);
        }
    }
}
