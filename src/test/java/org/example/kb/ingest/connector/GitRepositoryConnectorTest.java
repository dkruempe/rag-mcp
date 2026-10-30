package org.example.kb.ingest.connector;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.eclipse.jgit.api.Git;
import org.example.kb.config.KbProperties;
import org.example.kb.domain.SourceKind;
import org.example.kb.domain.SourceRecord;
import org.example.kb.domain.norm.NormDoc;
import org.example.kb.domain.norm.NormSection;
import org.example.kb.ingest.IngestCandidate;
import org.example.kb.ingest.RawDocument;
import org.example.kb.ingest.SourceConfig;
import org.example.kb.ingest.SourceConfigCodec;
import org.example.kb.ingest.parse.AsciiDocParser;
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
