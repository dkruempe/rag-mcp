package io.github.dkruempe.kb.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.config.RankingProfileCodec;
import io.github.dkruempe.kb.store.RankingProfileRecord;
import io.github.dkruempe.kb.store.RankingProfileRepository;
import org.junit.jupiter.api.Test;

class RankingProfileResolverTest {

    private final KbProperties properties = new KbProperties();
    private final RankingProfileRepository repository = mock(RankingProfileRepository.class);
    private final RankingProfileCodec codec = new RankingProfileCodec();

    @Test
    void yamlSelectionKeepsTheSymmetricAliasAndMapOrder() {
        KbProperties.ProductProfile platform = profile("OR");
        properties.getProducts().put("db2-luw", platform);
        when(repository.findAll()).thenReturn(List.of());
        RankingProfileResolver resolver = resolver();

        EffectiveProductProfile alias = resolver.resolve("db2");
        EffectiveProductProfile platformRequest = resolver.resolve("db2-luw");

        assertThat(alias.yamlKey()).isEqualTo("db2-luw");
        assertThat(alias.profile().getBm25Operator()).isEqualTo("OR");
        assertThat(platformRequest.yamlKey()).isEqualTo("db2-luw");
        assertThat(platformRequest.fromDatabase()).isFalse();
    }

    @Test
    void sparseDatabaseOverridePreservesYamlAnchorsAndOtherFields() {
        KbProperties.ProductProfile yaml = profile("AND");
        yaml.setRrfBm25Weight(2.0);
        yaml.setAnchors(List.of(new KbProperties.AnchorRule()));
        properties.getProducts().put("maven", yaml);
        when(repository.findAll()).thenReturn(List.of(row("maven",
                "{\"version\":1,\"bm25Operator\":\"OR\"}")));
        RankingProfileResolver resolver = resolver();

        EffectiveProductProfile effective = resolver.resolve("maven");

        assertThat(effective.dbKey()).isEqualTo("maven");
        assertThat(effective.profile().getBm25Operator()).isEqualTo("OR");
        assertThat(effective.profile().getRrfBm25Weight()).isEqualTo(2.0);
        assertThat(effective.profile().getAnchors()).hasSize(1);
        assertThat(yaml.getBm25Operator()).isEqualTo("AND");
    }

    @Test
    void exactDatabaseKeyWinsOverTheAliasAndPlatformsUseTheSymmetricFallback() {
        when(repository.findAll()).thenReturn(List.of(
                row("db2", "{\"version\":1,\"rrfBm25Weight\":3.0}"),
                row("db2-luw", "{\"version\":1,\"rrfBm25Weight\":4.0}")));
        RankingProfileResolver resolver = resolver();

        assertThat(resolver.resolve("db2-luw").profile().getRrfBm25Weight()).isEqualTo(4.0);
        assertThat(resolver.resolve("db2-zos").profile().getRrfBm25Weight()).isEqualTo(3.0);
        assertThat(resolver.resolve("db2").profile().getRrfBm25Weight()).isEqualTo(3.0);
    }

    @Test
    void invalidRowsAreSkippedAndReported() {
        when(repository.findAll()).thenReturn(List.of(
                row("db2", "{\"version\":1,\"unknownKey\":true}"),
                row("cics", "{\"version\":1,\"mmrLambda\":2.0}")));
        RankingProfileResolver resolver = resolver();

        assertThat(resolver.resolve("db2").fromDatabase()).isFalse();
        assertThat(resolver.parseErrors()).hasSize(2);
        assertThat(resolver.parseErrors().get(0)).contains("db2");
    }

    private RankingProfileResolver resolver() {
        RankingProfileResolver resolver =
                new RankingProfileResolver(properties, repository, codec);
        resolver.afterPropertiesSet();
        return resolver;
    }

    private static RankingProfileRecord row(String product, String json) {
        return new RankingProfileRecord(product, json, 1, Instant.parse("2026-12-11T00:00:00Z"),
                "admin");
    }

    private static KbProperties.ProductProfile profile(String operator) {
        KbProperties.ProductProfile profile = new KbProperties.ProductProfile();
        profile.setBm25Operator(operator);
        return profile;
    }
}
