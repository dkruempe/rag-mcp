package io.github.dkruempe.kb.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.FileSystemResource;

class ProductProfileBindingTest {

    @Test
    void bindsAnchorsCanonicalRulesAndOverrides(@TempDir Path tempDir) throws IOException {
        Path yaml = tempDir.resolve("products.yml");
        Files.writeString(yaml, """
                kb:
                  products:
                    my-wiki:
                      bm25-operator: or
                      rrf-bm25-weight: 2.5
                      max-chunks-per-doc: 5
                      anchors:
                        - when-any: ["install", "setup"]
                          text: "installation"
                          term: true
                          title-boost: 30
                        - when: ["brightness", "light"]
                          unless: ["bind"]
                          text: "options in yaml"
                          heading-boost: 40
                      canonical-rules:
                        - when-any: ["execution plan", "ausführungsplan"]
                          append: "EXPLAIN"
                """);

        KbProperties properties = bind(yaml.toFile().getAbsolutePath());

        KbProperties.ProductProfile profile = properties.getProducts().get("my-wiki");
        assertThat(profile).isNotNull();
        assertThat(profile.getBm25Operator()).isEqualTo("OR");
        assertThat(profile.getRrfBm25Weight()).isEqualTo(2.5);
        assertThat(profile.getMaxChunksPerDoc()).isEqualTo(5);
        assertThat(profile.getAnchors()).hasSize(2);

        KbProperties.AnchorRule install = profile.getAnchors().get(0);
        assertThat(install.getWhenAny()).containsExactly("install", "setup");
        assertThat(install.getText()).isEqualTo("installation");
        assertThat(install.isTerm()).isTrue();
        assertThat(install.getTitleBoost()).isEqualTo(30.0f);

        KbProperties.AnchorRule heading = profile.getAnchors().get(1);
        assertThat(heading.getWhen()).containsExactly("brightness", "light");
        assertThat(heading.getUnless()).containsExactly("bind");
        assertThat(heading.getHeadingBoost()).isEqualTo(40.0f);
        assertThat(heading.getTitleBoost()).isZero();

        assertThat(profile.getCanonicalRules()).hasSize(1);
        assertThat(profile.getCanonicalRules().get(0).getAppend()).isEqualTo("EXPLAIN");
        assertThat(profile.getCanonicalRules().get(0).getWhenAny())
                .containsExactly("execution plan", "ausführungsplan");
    }

    private static KbProperties bind(String file) throws IOException {
        YamlPropertySourceLoader loader = new YamlPropertySourceLoader();
        List<PropertySource<?>> sources = loader.load(file,
                new FileSystemResource(Path.of(file)));
        StandardEnvironment environment = new StandardEnvironment();
        sources.forEach(environment.getPropertySources()::addFirst);
        return Binder.get(environment).bind("kb", KbProperties.class).get();
    }
}
