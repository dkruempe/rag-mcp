package org.example.kb.ingest.connector;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.eclipse.jgit.api.Git;
import org.example.kb.config.KbProperties;
import org.example.kb.domain.SourceKind;
import org.example.kb.domain.SourceRecord;
import org.example.kb.ingest.IngestCandidate;
import org.example.kb.ingest.RawDocument;
import org.example.kb.ingest.SourceConfigCodec;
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
