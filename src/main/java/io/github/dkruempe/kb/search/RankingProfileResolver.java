package io.github.dkruempe.kb.search;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.config.RankingProfileCodec;
import io.github.dkruempe.kb.config.RankingProfilePayload;
import io.github.dkruempe.kb.store.RankingProfileRecord;
import io.github.dkruempe.kb.store.RankingProfileRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.context.annotation.DependsOn;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Resolves the effective per-product ranking profile. The YAML profile keeps
 * its existing selection semantics; a DB row is an overlay of present fields.
 */
@Component
@DependsOn("databaseBootstrap")
public class RankingProfileResolver implements InitializingBean {

    private static final Logger log = LoggerFactory.getLogger(RankingProfileResolver.class);

    private final KbProperties properties;
    private final RankingProfileRepository repository;
    private final RankingProfileCodec codec;

    private volatile Map<String, RankingProfilePayload> overrides = Map.of();
    private volatile List<String> parseErrors = List.of();

    public RankingProfileResolver(KbProperties properties, RankingProfileRepository repository,
            RankingProfileCodec codec) {
        this.properties = properties;
        this.repository = repository;
        this.codec = codec;
    }

    @Override
    public void afterPropertiesSet() {
        reload();
    }

    /** Rebuilds the DB overlay from the table; invalid rows are skipped and reported. */
    public synchronized void reload() {
        Map<String, RankingProfilePayload> parsed = new TreeMap<>();
        List<String> errors = new ArrayList<>();
        for (RankingProfileRecord row : repository.findAll()) {
            try {
                parsed.put(row.product(), codec.parse(row.profileJson()));
            } catch (RuntimeException e) {
                errors.add(row.product() + ": " + e.getMessage());
                log.warn("Ignoring invalid ranking profile for '{}': {}", row.product(),
                        e.getMessage());
            }
        }
        overrides = Map.copyOf(parsed);
        parseErrors = List.copyOf(errors);
    }

    @EventListener
    void onRankingProfileChanged(RankingProfileChangedEvent event) {
        reload();
    }

    public List<String> parseErrors() {
        return parseErrors;
    }

    /** True when any stored profile wants the cross-encoder model warmed. */
    public boolean needsRerankModel() {
        return overrides.values().stream().anyMatch(payload ->
                Boolean.TRUE.equals(payload.crossEncoderEnabled())
                        || Boolean.TRUE.equals(payload.passageRerankEnabled()));
    }

    /**
     * YAML profile selection stays exactly as before; the DB row is selected by
     * the same {@link ProductScope#appliesToScope} rule and overlaid field-wise.
     */
    public EffectiveProductProfile resolve(String product) {
        if (product == null || product.isBlank()) {
            return new EffectiveProductProfile(product, null, null,
                    new KbProperties.ProductProfile());
        }
        Map.Entry<String, KbProperties.ProductProfile> yaml =
                ProductProfiles.findEntry(properties.getProducts(), product);
        Map.Entry<String, RankingProfilePayload> db = findOverride(product);
        KbProperties.ProductProfile merged = yaml == null
                ? new KbProperties.ProductProfile()
                : yaml.getValue().copy();
        if (db != null) {
            db.getValue().mergeInto(merged);
        }
        return new EffectiveProductProfile(product, yaml == null ? null : yaml.getKey(),
                db == null ? null : db.getKey(), merged);
    }

    private Map.Entry<String, RankingProfilePayload> findOverride(String product) {
        Map<String, RankingProfilePayload> current = overrides;
        if (current.isEmpty()) {
            return null;
        }
        String requested = ProductScope.normalize(product);
        RankingProfilePayload exact = current.get(requested);
        if (exact != null) {
            return Map.entry(requested, exact);
        }
        for (Map.Entry<String, RankingProfilePayload> entry : current.entrySet()) {
            if (ProductScope.appliesToScope(entry.getKey(), product)) {
                return entry;
            }
        }
        return null;
    }
}
