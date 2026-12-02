package io.github.dkruempe.kb.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import io.github.dkruempe.kb.ingest.connector.ConnectorException;
import io.github.dkruempe.kb.ingest.connector.SourceGlobs;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

class SourceConfigTest {

    private final SourceConfigCodec codec = new SourceConfigCodec(new ObjectMapper());

    @Test
    void readsGlobListsFromJson() {
        SourceConfig config = codec.parse("""
                {"includeGlobs":["source/*.markdown","source/**/*.markdown"],
                 "excludeGlobs":["source/_posts/**","source/_includes/**"]}
                """);

        assertThat(config.includeGlobs())
                .containsExactly("source/*.markdown", "source/**/*.markdown");
        assertThat(config.excludeGlobs())
                .containsExactly("source/_posts/**", "source/_includes/**");
        assertThat(config.includeGlobsOrDefault())
                .containsExactly("source/*.markdown", "source/**/*.markdown");
        assertThat(config.excludeGlobsOrDefault())
                .containsExactly("source/_posts/**", "source/_includes/**");
    }

    @Test
    void fallsBackToNonDefaultSingularGlobs() {
        SourceConfig config = codec.parse(
                "{\"includeGlob\":\"**/*.adoc\",\"excludeGlob\":\"drafts/**\"}");

        assertThat(config.includeGlobs()).isEmpty();
        assertThat(config.excludeGlobs()).isEmpty();
        assertThat(config.includeGlobsOrDefault()).containsExactly("**/*.adoc");
        assertThat(config.excludeGlobsOrDefault()).containsExactly("drafts/**");
    }

    @Test
    void defaultsIncludeGlobToWildcardAndExcludeToEmpty() {
        SourceConfig config = codec.parse("{}");

        assertThat(config.includeGlob()).isEqualTo("*");
        assertThat(config.includeGlobsOrDefault()).containsExactly("*");
        assertThat(config.excludeGlobsOrDefault()).isEmpty();
    }

    @Test
    void nonEmptyListsWinOverSingularFields() {
        SourceConfig config = codec.parse("""
                {"includeGlob":"**/*.adoc","excludeGlob":"drafts/**",
                 "includeGlobs":["*.markdown"],"excludeGlobs":["_posts/**"]}
                """);

        assertThat(config.includeGlobsOrDefault()).containsExactly("*.markdown");
        assertThat(config.excludeGlobsOrDefault()).containsExactly("_posts/**");
    }

    @Test
    void blankGlobListsBehaveLikeNoFilter() {
        SourceConfig config = codec.parse(
                "{\"includeGlobs\":[\"\"],\"excludeGlobs\":[\"  \"]}");

        assertThat(config.includeGlobs()).isEmpty();
        assertThat(config.excludeGlobs()).isEmpty();
        assertThat(config.includeGlobsOrDefault()).containsExactly("*");
        assertThat(config.excludeGlobsOrDefault()).isEmpty();
        assertThat(SourceGlobs.hasExplicitFilter(config)).isFalse();
    }

    @Test
    void trimsGlobEntriesAndDropsBlankOnes() {
        SourceConfig config = codec.parse(
                "{\"includeGlobs\":[\" docs/** \",\"\",\"  \",\"guides/*.md\"]}");

        assertThat(config.includeGlobsOrDefault())
                .containsExactly("docs/**", "guides/*.md");
    }

    @Test
    void blankOnlyGlobListsAreRejectedByTheCompiler() {
        assertThatThrownBy(() -> SourceGlobs.compile(List.of("", "  ")))
                .isInstanceOf(ConnectorException.class)
                .hasMessageContaining("invalid/empty glob list");
        assertThat(SourceGlobs.compile(List.of()).isEmpty()).isTrue();
        assertThat(SourceGlobs.compile(null).isEmpty()).isTrue();
    }

    @Test
    void sevenArgumentConstructorRemainsCompatible() {
        SourceConfig config = new SourceConfig(
                "db2", "11.5", "de", "main", "*.html", "drafts/**", false);

        assertThat(config.product()).isEqualTo("db2");
        assertThat(config.includeGlob()).isEqualTo("*.html");
        assertThat(config.excludeGlob()).isEqualTo("drafts/**");
        assertThat(config.recursiveEnabled()).isFalse();
        assertThat(config.includeGlobs()).isEmpty();
        assertThat(config.excludeGlobs()).isEmpty();
        assertThat(config.includeGlobsOrDefault()).containsExactly("*.html");
        assertThat(config.excludeGlobsOrDefault()).containsExactly("drafts/**");
    }
}
