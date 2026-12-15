package io.github.dkruempe.kb.config;

import java.nio.charset.StandardCharsets;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.stereotype.Component;

/**
 * Parses and writes the sparse ranking-profile JSON stored in
 * {@code ranking_profile.profile_json}. Unknown keys are rejected so a typo
 * fails the save instead of silently weakening a measured setting.
 */
@Component
public class RankingProfileCodec {

    static final int MAX_BYTES = 64 * 1024;

    private final ObjectMapper mapper = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    public RankingProfilePayload parse(String json) {
        if (json == null || json.isBlank()) {
            throw new IllegalArgumentException("Ranking profile JSON is empty");
        }
        if (json.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            throw new IllegalArgumentException("Ranking profile is larger than " + MAX_BYTES
                    + " bytes");
        }
        RankingProfilePayload payload;
        try {
            payload = mapper.readValue(json, RankingProfilePayload.class);
        } catch (JacksonException e) {
            throw new IllegalArgumentException(
                    "Invalid ranking profile JSON: " + e.getOriginalMessage(), e);
        }
        if (payload == null) {
            throw new IllegalArgumentException("Ranking profile JSON is empty");
        }
        // Validate ranges through the ProductProfile setters without persisting.
        payload.toProfile();
        return payload;
    }

    public String write(RankingProfilePayload payload) {
        payload.toProfile();
        try {
            return mapper.writeValueAsString(payload);
        } catch (JacksonException e) {
            throw new IllegalArgumentException("Cannot write ranking profile JSON", e);
        }
    }
}
