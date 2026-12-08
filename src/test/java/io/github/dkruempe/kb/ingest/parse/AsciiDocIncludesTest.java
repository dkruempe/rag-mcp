package io.github.dkruempe.kb.ingest.parse;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AsciiDocIncludesTest {

    @TempDir
    Path root;

    @Test
    void expandsRelativeAndNestedIncludes() throws IOException {
        Path partials = Files.createDirectories(root.resolve("partials"));
        write(partials.resolve("intro.adoc"), "Intro prose.\ninclude::nested.adoc[]\n");
        write(partials.resolve("nested.adoc"), "Nested prose.\n");
        Path page = write(root.resolve("page.adoc"),
                "= Page\n\ninclude::partials/intro.adoc[]\n\nAfter.\n");

        String expanded = AsciiDocIncludes.expand(
                Files.readString(page), page, root);

        assertThat(expanded)
                .contains("Intro prose.")
                .contains("Nested prose.")
                .contains("After.")
                .doesNotContain("include::");
    }

    @Test
    void resolvesAntoraPartialsInTheCurrentModule() throws IOException {
        Path module = Files.createDirectories(root.resolve("modules/ROOT"));
        Files.createDirectories(module.resolve("partials"));
        write(module.resolve("partials/attributes.adoc"), ":product-name: Demo\n");
        Path page = write(module.resolve("pages/index.adoc"),
                "= Index\n\ninclude::partial$attributes.adoc[]\n\nBody.\n");

        String expanded = AsciiDocIncludes.expand(
                Files.readString(page), page, root);

        assertThat(expanded)
                .contains(":product-name: Demo")
                .doesNotContain("partial$");
    }

    @Test
    void dropsRemoteMissingAndEscapingIncludes() throws IOException {
        Path outside = write(root.getParent().resolve("outside-" + root.getFileName() + ".adoc"),
                "SECRET");
        Path page = write(root.resolve("page.adoc"), """
                = Page

                include::https://example.test/remote.adoc[]
                include::../%s[]
                include::missing.adoc[]
                include::{partialsdir}/x.adoc[]

                Kept prose.
                """.formatted(outside.getFileName()));

        String expanded = AsciiDocIncludes.expand(
                Files.readString(page), page, root);

        assertThat(expanded)
                .contains("Kept prose.")
                .doesNotContain("SECRET")
                .doesNotContain("example.test")
                .doesNotContain("include::");
    }

    @Test
    void cutsIncludeCycles() throws IOException {
        write(root.resolve("a.adoc"), "A before.\ninclude::b.adoc[]\nA after.\n");
        write(root.resolve("b.adoc"), "B before.\ninclude::a.adoc[]\nB after.\n");
        Path page = root.resolve("a.adoc");

        String expanded = AsciiDocIncludes.expand(
                Files.readString(page), page, root);

        assertThat(expanded)
                .contains("A before.")
                .contains("B before.")
                .contains("B after.")
                .contains("A after.");
    }

    @Test
    void resolvesComponentQualifiedAntoraPartials() throws IOException {
        Path antora = Files.createDirectories(root.resolve("docs/antora/modules"));
        write(antora.resolve("reference/partials/dockerfile"), "FROM demo:latest\n");
        Path page = write(antora.resolve("ROOT/pages/index.adoc"),
                "= Index\n\ninclude::reference:partial$dockerfile[]\n\nBody.\n");

        String expanded = AsciiDocIncludes.expand(
                Files.readString(page), page, root);

        assertThat(expanded)
                .contains("FROM demo:latest")
                .contains("Body.")
                .doesNotContain("reference:partial$");
    }

    @Test
    void appendsAdocWhenTheComponentTargetHasNoExtension() throws IOException {
        Path antora = Files.createDirectories(root.resolve("docs/antora/modules"));
        write(antora.resolve("api/partials/nav.adoc"), "Navigation prose.\n");
        Path page = write(antora.resolve("ROOT/pages/index.adoc"),
                "= Index\n\ninclude::api:partial$nav[]\n");

        String expanded = AsciiDocIncludes.expand(
                Files.readString(page), page, root);

        assertThat(expanded).contains("Navigation prose.");
    }

    @Test
    void dropsComponentTargetsThatEscapeTheRoot() throws IOException {
        Path page = write(root.resolve("docs/antora/modules/ROOT/pages/index.adoc"),
                "= Index\n\ninclude::../../../../outside:partial$x[]\n");

        String expanded = AsciiDocIncludes.expand(
                Files.readString(page), page, root);

        assertThat(expanded).doesNotContain("include::");
    }

    @Test
    void leavesContentUnchangedWithoutFileContext() {
        String content = "= Page\n\ninclude::x.adoc[]\n";
        assertThat(AsciiDocIncludes.expand(content, null, null)).isEqualTo(content);
    }

    private static Path write(Path path, String content) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, content, StandardCharsets.UTF_8);
        return path;
    }
}
