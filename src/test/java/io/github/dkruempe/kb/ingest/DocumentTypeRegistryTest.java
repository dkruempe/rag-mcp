package io.github.dkruempe.kb.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import io.github.dkruempe.kb.config.KbProperties;
import org.junit.jupiter.api.Test;

class DocumentTypeRegistryTest {

    @Test
    void keepsBuiltInsAndAddsConfiguredExtensions() {
        KbProperties properties = new KbProperties();
        KbProperties.DocumentType plain = new KbProperties.DocumentType();
        plain.setExtensions(List.of("txt", ".LOG"));
        plain.setParser("plain-text");
        KbProperties.DocumentType rst = new KbProperties.DocumentType();
        rst.setExtensions(List.of(".rst"));
        rst.setMime("text/x-rst");
        properties.getIngest().setDocumentTypes(List.of(plain, rst));

        DocumentTypeRegistry registry = new DocumentTypeRegistry(properties);

        assertThat(registry.mimeFor("notes.TXT")).contains("text/plain");
        assertThat(registry.mimeFor("server.log")).contains("text/plain");
        assertThat(registry.mimeFor("guide.rst")).contains("text/x-rst");
        assertThat(registry.mimeFor("page.md")).contains("text/markdown");
        assertThat(registry.extensions()).contains(".md", ".txt", ".log", ".rst");
    }

    @Test
    void rejectsAnUnknownParserName() {
        KbProperties properties = new KbProperties();
        KbProperties.DocumentType type = new KbProperties.DocumentType();
        type.setExtensions(List.of(".docx"));
        type.setParser("word");
        properties.getIngest().setDocumentTypes(List.of(type));

        assertThatThrownBy(() -> new DocumentTypeRegistry(properties))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("unknown parser");
    }

    @Test
    void rejectsAnEntryWithoutMimeOrParser() {
        KbProperties properties = new KbProperties();
        KbProperties.DocumentType type = new KbProperties.DocumentType();
        type.setExtensions(List.of(".foo"));
        properties.getIngest().setDocumentTypes(List.of(type));

        assertThatThrownBy(() -> new DocumentTypeRegistry(properties))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("mime or parser");
    }
}
