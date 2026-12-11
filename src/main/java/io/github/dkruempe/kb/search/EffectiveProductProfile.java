package io.github.dkruempe.kb.search;

import io.github.dkruempe.kb.config.KbProperties;

/**
 * Resolved ranking profile for one request product: the YAML profile (or empty)
 * with the DB override merged in.
 *
 * @param product  request product as supplied
 * @param yamlKey  YAML profile key that applied, or null
 * @param dbKey    DB override key that applied, or null
 * @param profile  merged profile; never null
 */
public record EffectiveProductProfile(String product, String yamlKey, String dbKey,
        KbProperties.ProductProfile profile) {

    public boolean fromDatabase() {
        return dbKey != null;
    }

    public boolean fromYaml() {
        return yamlKey != null;
    }
}
