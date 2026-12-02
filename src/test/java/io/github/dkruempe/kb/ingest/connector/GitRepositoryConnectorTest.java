package io.github.dkruempe.kb.ingest.connector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.eclipse.jgit.api.Git;
import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.domain.norm.NormDoc;
import io.github.dkruempe.kb.domain.norm.NormSection;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.RawDocument;
import io.github.dkruempe.kb.ingest.SourceConfig;
import io.github.dkruempe.kb.ingest.SourceConfigCodec;
import io.github.dkruempe.kb.ingest.parse.AsciiDocParser;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.ObjectMapper;

class GitRepositoryConnectorTest {

    @TempDir
    Path tempDir;

    @Test
    void clonesScansUpdatesAndFetchesFiles() throws Exception {
        Path remote = tempDir.resolve("remote");
        Files.createDirectories(remote.resolve("docs"));
        Files.writeString(remote.resolve("docs/index.adoc"), """
                = Build Systems

                == Dependency Management

                Spring Boot manages dependency versions.
                """);
        Files.writeString(remote.resolve("docs/ignored.txt"), "not documentation");
        commitAll(remote);

        KbProperties properties = new KbProperties();
        properties.setHome(tempDir.resolve("home").toString());
        GitRepositoryConnector connector = new GitRepositoryConnector(properties,
                new SourceConfigCodec(new ObjectMapper()));

        SourceRecord source = new SourceRecord(1L, SourceKind.GIT_REPO, "spring-docs",
                remote.toString(), "APACHE2",
                "{\"ref\":\"main\",\"subdir\":\"docs\",\"product\":\"spring-boot\",\"lang\":\"en\"}",
                true, null);

        List<IngestCandidate> first = connector.discover(source).candidates();
        assertThat(first).hasSize(1);
        IngestCandidate candidate = first.get(0);
        assertThat(candidate.externalId()).isEqualTo("docs/index.adoc");
        assertThat(candidate.mime()).isEqualTo("text/asciidoc");
        assertThat(candidate.product()).isEqualTo("spring-boot");
        assertThat(candidate.uri()).startsWith("file:");

        RawDocument raw = connector.fetch(source, candidate);
        assertThat(new String(raw.content(), java.nio.charset.StandardCharsets.UTF_8))
                .contains("Dependency Management");

        // New commit in the remote -> the cached checkout must be updated.
        Files.writeString(remote.resolve("docs/guide.adoc"), """
                = Guide

                == Configuration

                Use properties for configuration.
                """);
        commitAll(remote);
        assertThat(connector.discover(source).candidates()).hasSize(2);

        // Deletion is reflected in discovery; the batch job turns it into DELETED.
        Files.delete(remote.resolve("docs/guide.adoc"));
        commitAll(remote);
        List<IngestCandidate> afterDelete = connector.discover(source).candidates();
        assertThat(afterDelete).hasSize(1);
        assertThat(afterDelete.get(0).externalId()).isEqualTo("docs/index.adoc");
    }

    @Test
    void respectsIncludeGlobAndUpdateFalse() throws Exception {
        Path remote = tempDir.resolve("remote2");
        Files.createDirectories(remote.resolve("docs/nested"));
        Files.writeString(remote.resolve("docs/index.adoc"), "= Index\n\nText.\n");
        Files.writeString(remote.resolve("docs/nested/other.md"), "# Other\n\nText.\n");
        commitAll(remote);

        KbProperties properties = new KbProperties();
        properties.setHome(tempDir.resolve("home2").toString());
        GitRepositoryConnector connector = new GitRepositoryConnector(properties,
                new SourceConfigCodec(new ObjectMapper()));

        SourceRecord source = new SourceRecord(2L, SourceKind.GIT_REPO, "repo2",
                remote.toString(), "TEST",
                "{\"ref\":\"main\",\"subdir\":\"docs\",\"includeGlob\":\"**/*.md\",\"update\":false}",
                true, null);
        List<IngestCandidate> candidates = connector.discover(source).candidates();
        assertThat(candidates).extracting(IngestCandidate::externalId)
                .containsExactly("docs/nested/other.md");
    }

    @Test
    void explicitFilterThatSelectsNothingReturnsPartialWithoutIdSweep() throws Exception {
        Path remote = tempDir.resolve("remote-empty-filter");
        Files.createDirectories(remote.resolve("docs"));
        Files.writeString(remote.resolve("docs/index.adoc"), "= Index\n\nText.\n");
        commitAll(remote);

        SourceRecord source = new SourceRecord(10L, SourceKind.GIT_REPO, "empty-filter-docs",
                remote.toString(), "TEST",
                "{\"ref\":\"main\",\"subdir\":\"docs\",\"includeGlob\":\"**/*.md\"}",
                true, null);

        Discovery discovery = connectorFor("home-empty-filter").discover(source);

        assertThat(discovery.candidates()).isEmpty();
        assertThat(discovery.complete()).isFalse();
        assertThat(discovery.allExternalIds()).isNull();
    }

    @Test
    void repositoryWithoutDocumentsAndDefaultFiltersIsCompleteEmpty() throws Exception {
        Path remote = tempDir.resolve("remote-no-docs");
        Files.createDirectories(remote.resolve("docs"));
        Files.writeString(remote.resolve("docs/notes.txt"), "not documentation");
        commitAll(remote);

        SourceRecord source = new SourceRecord(11L, SourceKind.GIT_REPO, "no-docs",
                remote.toString(), "TEST", "{\"ref\":\"main\",\"subdir\":\"docs\"}", true, null);

        Discovery discovery = connectorFor("home-no-docs").discover(source);

        assertThat(discovery.candidates()).isEmpty();
        assertThat(discovery.complete()).isTrue();
        assertThat(discovery.allExternalIds()).isEmpty();
    }

    @Test
    void appliesIncludeAndExcludeGlobListsWithSubdirPrefix() throws Exception {
        Path remote = tempDir.resolve("remote-globs");
        Files.createDirectories(remote.resolve("source/_integrations"));
        Files.createDirectories(remote.resolve("source/_posts"));
        Files.createDirectories(remote.resolve("source/_includes"));
        Files.writeString(remote.resolve("source/_integrations/x.markdown"),
                "# Integration\n\nText.\n");
        Files.writeString(remote.resolve("source/index.markdown"), "# Index\n\nText.\n");
        Files.writeString(remote.resolve("source/_posts/y.markdown"), "# Post\n\nText.\n");
        Files.writeString(remote.resolve("source/_includes/z.html"),
                "<html><body>Include</body></html>");
        commitAll(remote);

        SourceRecord source = new SourceRecord(7L, SourceKind.GIT_REPO, "ha-docs",
                remote.toString(), "CC-BY-NC-SA-4.0",
                "{\"ref\":\"main\",\"subdir\":\"source\","
                        + "\"includeGlobs\":[\"source/*.markdown\",\"source/**/*.markdown\"],"
                        + "\"excludeGlobs\":[\"source/_posts/**\",\"source/_includes/**\"]}",
                true, null);

        List<IngestCandidate> candidates = connectorFor("home-globs").discover(source).candidates();

        // Glob paths are checkout-relative and therefore keep the "source/" prefix.
        assertThat(candidates).extracting(IngestCandidate::externalId)
                .containsExactly("source/_integrations/x.markdown", "source/index.markdown")
                .doesNotContain("source/_posts/y.markdown", "source/_includes/z.html");
    }

    @Test
    void ordersCandidatesByNavFile() throws Exception {
        Path remote = tempDir.resolve("remote-nav");
        Files.createDirectories(remote.resolve("docs"));
        Files.writeString(remote.resolve("docs/nav.adoc"), """
                ****
                * xref:zeta.adoc[Zeta]
                * xref:alpha.adoc[Alpha]
                ****
                """);
        Files.writeString(remote.resolve("docs/alpha.adoc"), "= Alpha\n\nText.\n");
        Files.writeString(remote.resolve("docs/zeta.adoc"), "= Zeta\n\nText.\n");
        Files.writeString(remote.resolve("docs/middle.adoc"), "= Middle\n\nText.\n");
        commitAll(remote);

        KbProperties properties = new KbProperties();
        properties.setHome(tempDir.resolve("home-nav").toString());
        GitRepositoryConnector connector = new GitRepositoryConnector(properties,
                new SourceConfigCodec(new ObjectMapper()));

        SourceRecord source = new SourceRecord(3L, SourceKind.GIT_REPO, "nav-docs",
                remote.toString(), "APACHE2", "{\"ref\":\"main\",\"subdir\":\"docs\"}", true, null);

        List<IngestCandidate> candidates = connector.discover(source).candidates();

        // nav.adoc itself is navigation, not a document; listed pages come first,
        // unlisted pages keep path order afterwards.
        assertThat(candidates).extracting(IngestCandidate::externalId)
                .containsExactly("docs/zeta.adoc", "docs/alpha.adoc", "docs/middle.adoc");
    }

    @Test
    void clonesLightweightAndAnnotatedTagsAndKeepsThePin() throws Exception {
        Path remote = tempDir.resolve("remote-tags");
        Files.createDirectories(remote.resolve("docs"));
        Files.writeString(remote.resolve("docs/index.adoc"), "= Release One\n\nPinned text.\n");
        commitAll(remote);
        tag(remote, "v1", false);

        Files.writeString(remote.resolve("docs/index.adoc"), "= Release Two\n\nAnnotated text.\n");
        commitAll(remote);
        tag(remote, "v2", true);

        // A commit after the tags must not be visible in a tag-pinned checkout.
        Files.writeString(remote.resolve("docs/index.adoc"), "= Moving Branch\n\nBranch only.\n");
        commitAll(remote);

        GitRepositoryConnector connector = connectorFor("home-tags");

        assertThat(textOf(connector, source(4L, "tags-docs", remote, "v1")))
                .contains("Pinned text.").doesNotContain("Annotated text.", "Branch only.");
        assertThat(textOf(connector, source(4L, "tags-docs", remote, "v2")))
                .contains("Annotated text.").doesNotContain("Branch only.");

        // Same tag, existing checkout: the pin still wins over the branch tip.
        assertThat(textOf(connector, source(4L, "tags-docs", remote, "v1")))
                .contains("Pinned text.").doesNotContain("Branch only.");
    }

    @Test
    void updatesAnExistingCheckoutWhenThePinnedTagMoves() throws Exception {
        Path remote = tempDir.resolve("remote-moved-tag");
        Files.createDirectories(remote.resolve("docs"));
        Files.writeString(remote.resolve("docs/index.adoc"), "= First\n\nFirst text.\n");
        commitAll(remote);
        tag(remote, "v1", false);

        GitRepositoryConnector connector = connectorFor("home-moved-tag");
        assertThat(textOf(connector, source(5L, "moved-docs", remote, "v1")))
                .contains("First text.");

        // Release tag was moved upstream (re-tagged on a new commit).
        Files.writeString(remote.resolve("docs/index.adoc"), "= Second\n\nSecond text.\n");
        commitAll(remote);
        tag(remote, "v1", true);

        assertThat(textOf(connector, source(5L, "moved-docs", remote, "v1")))
                .contains("Second text.").doesNotContain("First text.");
    }

    @Test
    void discoversHowToGuidesAndParsesTheirGuideTitle() throws Exception {
        Path remote = tempDir.resolve("remote-spring");
        Path modules = remote.resolve(
                "documentation/spring-boot-docs/src/docs/antora/modules");
        Files.createDirectories(modules.resolve("reference/pages/features"));
        Files.createDirectories(modules.resolve("how-to/pages"));
        Files.createDirectories(modules.resolve("how-to/partials"));
        Files.createDirectories(modules.resolve("appendix/pages/application-properties"));
        Files.writeString(modules.resolve("reference/pages/index.adoc"),
                "= Spring Boot Reference\n\nText.\n");
        Files.writeString(modules.resolve("reference/pages/features/logging.adoc"),
                "= Logging\n\n== Configure Logging\n\nText.\n");
        Files.writeString(modules.resolve("how-to/pages/properties-and-configuration.adoc"), """
                [[howto.properties-and-configuration]]
                = Properties and Configuration

                [[howto.properties-and-configuration.expand-properties]]
                == Automatically Expand Properties at Build Time

                Use the Maven resource filtering.
                """);
        Files.writeString(modules.resolve("how-to/partials/nav-how-to.adoc"),
                "* xref:properties-and-configuration.adoc[]\n");
        Files.writeString(modules.resolve("appendix/pages/application-properties/index.adoc"), """
                = Common Application Properties

                include::partial$configuration-properties/data.adoc[]
                """);
        commitAll(remote);

        SourceRecord source = new SourceRecord(6L, SourceKind.GIT_REPO, "spring-boot-docs",
                remote.toString(), "APACHE2",
                "{\"ref\":\"main\",\"subdir\":\"documentation/spring-boot-docs/src/docs/antora/modules\","
                        + "\"includeGlob\":\"**/{reference,how-to}/pages/**\","
                        + "\"product\":\"spring-boot\",\"version\":\"4.0\",\"lang\":\"en\"}",
                true, null);

        List<IngestCandidate> candidates = connectorFor("home-spring").discover(source).candidates();

        // How-to guides sit in their own Antora module; partials and the
        // include-only appendix page are not documents.
        assertThat(candidates).extracting(IngestCandidate::externalId).containsExactly(
                "documentation/spring-boot-docs/src/docs/antora/modules/how-to/pages/"
                        + "properties-and-configuration.adoc",
                "documentation/spring-boot-docs/src/docs/antora/modules/reference/pages/"
                        + "features/logging.adoc",
                "documentation/spring-boot-docs/src/docs/antora/modules/reference/pages/index.adoc");

        IngestCandidate guide = candidates.get(0);
        RawDocument raw = connectorFor("home-spring").fetch(source, guide);
        NormDoc doc = new AsciiDocParser().parse(raw, guide,
                new SourceConfig("spring-boot", "4.0", "en", null, null, null, true));
        assertThat(doc.title()).isEqualTo("Properties and Configuration");
        assertThat(doc.sections()).extracting(NormSection::heading)
                .contains("Automatically Expand Properties at Build Time");
    }

    @Test
    void excludesSymlinksAndRejectsFetchOutsideCheckout() throws Exception {
        Path remote = tempDir.resolve("remote-symlink");
        Files.createDirectories(remote.resolve("docs"));
        Files.writeString(remote.resolve("docs/index.adoc"), "= Index\n\nText.\n");
        try {
            Files.createSymbolicLink(remote.resolve("docs/leak.md"), Path.of("/etc/passwd"));
        } catch (UnsupportedOperationException | IOException e) {
            Assumptions.assumeTrue(false, "symlinks are not supported on this filesystem");
            return;
        }
        commitAll(remote);

        KbProperties properties = new KbProperties();
        properties.setHome(tempDir.resolve("home-symlink").toString());
        GitRepositoryConnector connector = new GitRepositoryConnector(properties,
                new SourceConfigCodec(new ObjectMapper()));
        SourceRecord source = new SourceRecord(9L, SourceKind.GIT_REPO, "symlink-docs",
                remote.toString(), "TEST", "{\"ref\":\"main\",\"subdir\":\"docs\"}", true, null);

        List<IngestCandidate> candidates = connector.discover(source).candidates();

        // The symlink is not a document, even though its target is a file.
        assertThat(candidates).extracting(IngestCandidate::externalId)
                .containsExactly("docs/index.adoc");

        Path clonedLink = tempDir.resolve(
                "home-symlink/repos/git_repo-symlink-docs/docs/leak.md");
        Assumptions.assumeTrue(Files.isSymbolicLink(clonedLink),
                "clone did not preserve the symlink");

        // A crafted candidate (as if discovery had listed it) must not read
        // outside the checkout.
        IngestCandidate crafted = new IngestCandidate("docs/leak.md",
                "file:" + clonedLink, "leak", "symlink-docs", null, "en", "text/markdown");
        assertThatThrownBy(() -> connector.fetch(source, crafted))
                .isInstanceOf(ConnectorException.class)
                .hasMessageContaining("outside repository checkout");
    }

    @Test
    void remoteUrlsInMessagesHideUserInfoAndQuery() {
        assertThat(GitRepositoryConnector.displayRemote(
                "https://user:secret@example.com/org/repo.git?token=abc#main"))
                .isEqualTo("https://example.com/org/repo.git");
        assertThat(GitRepositoryConnector.displayRemote("https://example.com/org/repo.git"))
                .isEqualTo("https://example.com/org/repo.git");
        assertThat(GitRepositoryConnector.displayRemote("ssh://user:token@host/repo?token=x"))
                .isEqualTo("ssh://host/repo");
        assertThat(GitRepositoryConnector.displayRemote("git@github.com:org/repo.git"))
                .isEqualTo("github.com:org/repo.git");
        assertThat(GitRepositoryConnector.displayRemote("user:secret@host.example:path/to/repo"))
                .isEqualTo("host.example:path/to/repo");
        assertThat(GitRepositoryConnector.displayRemote("/local/repo"))
                .isEqualTo("/local/repo");
        assertThat(GitRepositoryConnector.displayRemote("https://[broken"))
                .isEqualTo("<invalid-remote>");
    }

    @Test
    void candidateUriUsesACredentialFreeBaseForHttpAndFileRemotes() {
        SourceConfig config = new SourceConfigCodec(new ObjectMapper())
                .parse("{\"ref\":\"main\",\"subdir\":\"docs\"}");
        Path checkout = Path.of("/repos/repo");
        Path file = checkout.resolve("docs/index.adoc");

        SourceRecord https = new SourceRecord(12L, SourceKind.GIT_REPO, "github-docs",
                "https://user:token@github.com/org/repo.git?token=x", "TEST",
                "{\"ref\":\"main\",\"subdir\":\"docs\"}", true, null);
        String httpsUri = GitRepositoryConnector.uriFor(https, config, checkout, file);

        assertThat(httpsUri)
                .isEqualTo("https://github.com/org/repo/blob/main/docs/index.adoc")
                .doesNotContain("token", "user@");

        SourceRecord fileRemote = new SourceRecord(13L, SourceKind.GIT_REPO, "file-docs",
                "file:///tmp/repo", "TEST", "{\"ref\":\"main\",\"subdir\":\"docs\"}", true, null);
        String fileUri = GitRepositoryConnector.uriFor(fileRemote, config, checkout, file);

        assertThat(fileUri).startsWith("file:").doesNotContain("token", "user@");
    }

    @Test
    void jgitMessagesScrubUserInfoOfAnyScheme() {
        String remote = "https://example.com/org/repo.git";

        // The message repeats a normalized/percent-encoded variant, not the
        // exact configured remote, so only a generic scrub removes the secret.
        assertThat(GitRepositoryConnector.redactedMessage(
                "https://user%40corp:pa%20ss@example.com/org/repo.git: not authorized",
                remote))
                .isEqualTo("https://example.com/org/repo.git: not authorized");
        assertThat(GitRepositoryConnector.redactedMessage(
                "ssh://git:token@example.com/org/repo.git: connection refused", remote))
                .isEqualTo("ssh://example.com/org/repo.git: connection refused");
        assertThat(GitRepositoryConnector.redactedMessage(
                "git@github.com:org/repo.git: not found", "git@github.com:org/repo.git"))
                .isEqualTo("github.com:org/repo.git: not found");
        assertThat(GitRepositoryConnector.redactedMessage(
                "user:secret@host.example:path/to/repo: denied",
                "user:secret@host.example:path/to/repo"))
                .isEqualTo("host.example:path/to/repo: denied");
    }

    @Test
    void jgitMessagesScrubQueryTokensOfEverySchemeUrl() {
        String remote = "https://user%40corp:pa%20ss@example.com/org/repo.git";

        String redacted = GitRepositoryConnector.redactedMessage(
                "https://user%40corp:pa%20ss@example.com/org/repo.git?token=SECRET:"
                        + " not authorized; retry https://cdn.example.com/redirect?token=OTHER",
                remote);

        assertThat(redacted).doesNotContain("token=", "SECRET", "OTHER", "pa%20ss");
        assertThat(redacted)
                .contains("https://example.com/org/repo.git")
                .contains("https://cdn.example.com/redirect");
    }

    private GitRepositoryConnector connectorFor(String home) throws Exception {
        KbProperties properties = new KbProperties();
        properties.setHome(tempDir.resolve(home).toString());
        return new GitRepositoryConnector(properties, new SourceConfigCodec(new ObjectMapper()));
    }

    private static SourceRecord source(long id, String name, Path remote, String ref) {
        return new SourceRecord(id, SourceKind.GIT_REPO, name, remote.toString(), "APACHE2",
                "{\"ref\":\"" + ref + "\",\"subdir\":\"docs\",\"product\":\"spring-boot\","
                        + "\"version\":\"4.0\",\"lang\":\"en\",\"shallow\":true}",
                true, null);
    }

    private static String textOf(GitRepositoryConnector connector, SourceRecord source)
            throws Exception {
        List<IngestCandidate> candidates = connector.discover(source).candidates();
        assertThat(candidates).hasSize(1);
        RawDocument raw = connector.fetch(source, candidates.get(0));
        return new String(raw.content(), java.nio.charset.StandardCharsets.UTF_8);
    }

    private static void tag(Path repository, String name, boolean annotated) throws Exception {
        try (Git git = Git.open(repository.toFile())) {
            var command = git.tag().setName(name).setAnnotated(annotated).setForceUpdate(true);
            if (annotated) {
                command.setMessage("release " + name);
            }
            command.call();
        }
    }

    private static void commitAll(Path repository) throws Exception {
        Git git;
        if (Files.isDirectory(repository.resolve(".git"))) {
            git = Git.open(repository.toFile());
        } else {
            git = Git.init().setDirectory(repository.toFile()).setInitialBranch("main").call();
        }
        try (git) {
            git.add().addFilepattern(".").call();
            git.add().setUpdate(true).addFilepattern(".").call();
            git.commit()
                    .setMessage("docs")
                    .setAuthor("Test", "test@example.com")
                    .setCommitter("Test", "test@example.com")
                    .call();
        }
    }
}
