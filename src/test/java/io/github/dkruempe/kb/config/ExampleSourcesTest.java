package io.github.dkruempe.kb.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.eclipse.jgit.api.Git;
import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.SourceConfig;
import io.github.dkruempe.kb.ingest.SourceConfigCodec;
import io.github.dkruempe.kb.ingest.connector.ConnectorRegistry;
import io.github.dkruempe.kb.ingest.connector.GitRepositoryConnector;
import io.github.dkruempe.kb.ingest.connector.PublicWebConnector;
import io.github.dkruempe.kb.ingest.connector.SiteCrawlConnector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.FileSystemResource;

import tools.jackson.databind.ObjectMapper;

/**
 * Validates that the shipped example source files bind into {@link KbProperties},
 * parse into a {@link SourceConfig} and map to a registered connector. The Home
 * Assistant example is additionally run against a local fixture repository so
 * the include/exclude globs are exercised without network access and without
 * touching {@code ./data/repos}.
 */
class ExampleSourcesTest {

    private final SourceConfigCodec codec = new SourceConfigCodec(new ObjectMapper());

    @Test
    void homeAssistantExampleDeclaresTheExactGlobsAndResolvesItsConnector(@TempDir Path tempDir)
            throws Exception {
        KbProperties properties = bind("examples/home-assistant-docs.yml");

        assertThat(properties.getSources()).hasSize(1);
        KbProperties.SourceDefinition source = properties.getSources().get(0);
        assertThat(source.getKind()).isEqualTo(SourceKind.GIT_REPO);
        assertThat(source.getName()).isEqualTo("home-assistant-docs");
        assertThat(source.getBaseUri())
                .isEqualTo("https://github.com/home-assistant/home-assistant.io.git");
        assertThat(source.getLicenseTag()).isEqualTo("CC-BY-NC-SA-4.0");

        SourceConfig config = codec.parse(source.getConfigJson());
        assertThat(config.ref()).isEqualTo("current");
        assertThat(config.subdir()).isEqualTo("source");
        assertThat(config.product()).isEqualTo("home-assistant");
        assertThat(config.version()).isEqualTo("current");
        assertThat(config.lang()).isEqualTo("en");
        assertThat(config.shallow()).isTrue();
        assertThat(config.includeGlobs()).containsExactly(
                "source/*.markdown",
                "source/**/*.markdown",
                "source/*.md",
                "source/**/*.md");
        assertThat(config.excludeGlobs()).containsExactly(
                "source/_posts/**",
                "source/changelogs/**",
                "source/_includes/**",
                "source/_data/**",
                "source/_layouts/**",
                "source/_templates/**",
                "source/_integrations/_integration_docs_template.markdown");

        assertThat(registry(tempDir).connectorFor(source.getKind()))
                .isInstanceOf(GitRepositoryConnector.class);
    }

    @Test
    void publicWebExampleResolvesItsConnector(@TempDir Path tempDir) throws Exception {
        KbProperties properties = bind("examples/public-web.yml");

        assertThat(properties.getSources()).hasSize(1);
        KbProperties.SourceDefinition source = properties.getSources().get(0);
        assertThat(source.getKind()).isEqualTo(SourceKind.PUBLIC_WEB);

        SourceConfig config = codec.parse(source.getConfigJson());
        assertThat(config.sitemap()).isNotBlank();
        assertThat(registry(tempDir).connectorFor(source.getKind()))
                .isInstanceOf(PublicWebConnector.class);
    }

    @Test
    void typescriptExamplePinsTheHandbookBranchAndGlobs(@TempDir Path tempDir) throws Exception {
        KbProperties properties = bind("examples/typescript-handbook.yml");

        KbProperties.SourceDefinition source = properties.getSources().get(0);
        assertThat(source.getKind()).isEqualTo(SourceKind.GIT_REPO);
        assertThat(source.getName()).isEqualTo("typescript-handbook");
        assertThat(source.getLicenseTag()).isEqualTo("CC-BY-4.0");

        SourceConfig config = codec.parse(source.getConfigJson());
        assertThat(config.ref()).isEqualTo("v2");
        assertThat(config.subdir()).isEqualTo("packages/documentation/copy/en");
        assertThat(config.includeGlobs()).hasSize(4);
        assertThat(registry(tempDir).connectorFor(source.getKind()))
                .isInstanceOf(GitRepositoryConnector.class);
    }

    @Test
    void crawlerExamplesResolveTheSiteCrawlConnector(@TempDir Path tempDir) throws Exception {
        ConnectorRegistry registry = new ConnectorRegistry(List.of(
                new GitRepositoryConnector(home(tempDir), codec),
                new PublicWebConnector(codec),
                new SiteCrawlConnector(codec)));

        for (String example : List.of("examples/junit.yml", "examples/maven.yml")) {
            KbProperties properties = bind(example);
            KbProperties.SourceDefinition source = properties.getSources().get(0);
            assertThat(source.getKind()).isEqualTo(SourceKind.SITE_CRAWL);
            SourceConfig config = codec.parse(source.getConfigJson());
            assertThat(config.maxDepthOrDefault()).isEqualTo(2);
            assertThat(registry.connectorFor(source.getKind()))
                    .isInstanceOf(SiteCrawlConnector.class);
        }
    }

    @Test
    void sitemapExamplesScopeKubernetesAndGradleToTheirEnglishCurrentDocs() throws Exception {
        KbProperties kubernetes = bind("examples/kubernetes.yml");
        KbProperties.SourceDefinition k8sSource = kubernetes.getSources().get(0);
        assertThat(k8sSource.getKind()).isEqualTo(SourceKind.PUBLIC_WEB);
        assertThat(k8sSource.getName()).isEqualTo("kubernetes");
        SourceConfig k8s = codec.parse(k8sSource.getConfigJson());
        assertThat(k8s.sitemap()).isEqualTo("https://kubernetes.io/en/sitemap.xml");
        assertThat(k8s.includeGlobs()).containsExactly("docs/concepts/**");
        assertThat(k8s.product()).isEqualTo("kubernetes");

        KbProperties gradle = bind("examples/gradle.yml");
        KbProperties.SourceDefinition gradleSource = gradle.getSources().get(0);
        assertThat(gradleSource.getKind()).isEqualTo(SourceKind.PUBLIC_WEB);
        assertThat(gradleSource.getName()).isEqualTo("gradle");
        SourceConfig gradleConfig = codec.parse(gradleSource.getConfigJson());
        assertThat(gradleConfig.sitemap()).isEqualTo("https://docs.gradle.org/sitemap.xml");
        assertThat(gradleConfig.includeGlobs()).containsExactly("current/userguide/**");
        assertThat(gradleConfig.product()).isEqualTo("gradle");
    }

    @Test
    void postgresqlExamplePinsTheCurrentManualAndItsConnector(@TempDir Path tempDir)
            throws Exception {
        KbProperties properties = bind("examples/postgresql.yml");

        KbProperties.SourceDefinition source = properties.getSources().get(0);
        assertThat(source.getKind()).isEqualTo(SourceKind.PUBLIC_WEB);
        assertThat(source.getName()).isEqualTo("postgresql");
        assertThat(source.getLicenseTag()).isEqualTo("POSTGRESQL");

        SourceConfig config = codec.parse(source.getConfigJson());
        assertThat(config.sitemap()).isEqualTo("https://www.postgresql.org/sitemap.xml");
        assertThat(config.includeGlobs()).containsExactly("docs/current/**");
        assertThat(config.requestDelayMs()).isEqualTo(300);
        assertThat(config.product()).isEqualTo("postgresql");
        assertThat(registry(tempDir).connectorFor(source.getKind()))
                .isInstanceOf(PublicWebConnector.class);
    }

    @Test
    void dockerDocsExampleCoversTheDeveloperSections(@TempDir Path tempDir) throws Exception {
        KbProperties properties = bind("examples/docker-docs.yml");

        KbProperties.SourceDefinition source = properties.getSources().get(0);
        assertThat(source.getKind()).isEqualTo(SourceKind.PUBLIC_WEB);
        assertThat(source.getName()).isEqualTo("docker-docs");
        assertThat(source.getLicenseTag()).isEqualTo("APACHE-2.0");

        SourceConfig config = codec.parse(source.getConfigJson());
        assertThat(config.sitemap()).isEqualTo("https://docs.docker.com/sitemap.xml");
        assertThat(config.includeGlobs())
                .containsExactly("engine/**", "compose/**", "build/**");
        assertThat(config.excludeGlobs()).containsExactly("**/*release-notes*");
        assertThat(config.requestDelayMs()).isEqualTo(300);
        assertThat(registry(tempDir).connectorFor(source.getKind()))
                .isInstanceOf(PublicWebConnector.class);
    }

    @Test
    void homeAssistantGlobsDiscoverOnlyTheIncludedMarkdownFiles(@TempDir Path tempDir)
            throws Exception {
        KbProperties properties = bind("examples/home-assistant-docs.yml");
        String configJson = properties.getSources().get(0).getConfigJson();

        Path remote = tempDir.resolve("home-assistant.io");
        Files.createDirectories(remote.resolve("source/_integrations"));
        Files.createDirectories(remote.resolve("source/_posts"));
        Files.createDirectories(remote.resolve("source/_includes"));
        Files.writeString(remote.resolve("source/_integrations/x.markdown"),
                "# Integration\n\nText.\n");
        Files.writeString(remote.resolve("source/_integrations/_integration_docs_template.markdown"),
                "# Template\n\nPlaceholder.\n");
        Files.writeString(remote.resolve("source/index.markdown"), "# Index\n\nText.\n");
        Files.writeString(remote.resolve("source/_posts/y.markdown"), "# Post\n\nText.\n");
        Files.writeString(remote.resolve("source/_includes/z.html"),
                "<html><body>Include</body></html>");
        commit(remote, "current");

        KbProperties home = new KbProperties();
        home.setHome(tempDir.resolve("home").toString());
        GitRepositoryConnector connector = new GitRepositoryConnector(home, codec);
        SourceRecord source = new SourceRecord(1L, SourceKind.GIT_REPO, "home-assistant-docs",
                remote.toUri().toString(), "CC-BY-NC-SA-4.0", configJson, true, null);

        List<String> externalIds = connector.discover(source).candidates().stream()
                .map(IngestCandidate::externalId)
                .toList();

        assertThat(externalIds).containsExactly(
                "source/_integrations/x.markdown",
                "source/index.markdown");
        assertThat(externalIds).noneMatch(id -> id.contains("_posts") || id.contains("_includes"));
    }

    private ConnectorRegistry registry(Path tempDir) throws IOException {
        return new ConnectorRegistry(List.of(
                new GitRepositoryConnector(home(tempDir), codec),
                new PublicWebConnector(codec)));
    }

    private static KbProperties home(Path tempDir) {
        KbProperties home = new KbProperties();
        home.setHome(tempDir.resolve("home").toString());
        return home;
    }

    private static KbProperties bind(String example) throws IOException {
        YamlPropertySourceLoader loader = new YamlPropertySourceLoader();
        List<PropertySource<?>> sources = loader.load(example,
                new FileSystemResource(Path.of(example)));
        StandardEnvironment environment = new StandardEnvironment();
        sources.forEach(environment.getPropertySources()::addFirst);
        return Binder.get(environment).bind("kb", KbProperties.class).get();
    }

    private static void commit(Path repository, String branch) throws Exception {
        try (Git git = Git.init()
                .setDirectory(repository.toFile())
                .setInitialBranch(branch)
                .call()) {
            git.add().addFilepattern(".").call();
            git.commit()
                    .setMessage("fixture")
                    .setAuthor("Test", "test@example.com")
                    .setCommitter("Test", "test@example.com")
                    .call();
        }
    }
}
