package org.example.kb.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.example.kb.domain.SourceKind;
import org.example.kb.domain.SourceRecord;
import org.example.kb.store.SourceRepository;
import org.junit.jupiter.api.Test;

class SourceRegistrarTest {

    private final SourceRepository sources = mock(SourceRepository.class);

    @Test
    void keepsExistingSourceAndDoesNotOverwriteYamlChanges() {
        KbProperties properties = properties("docs", "https://yaml.example/docs");
        when(sources.findByName("docs")).thenReturn(Optional.of(new SourceRecord(
                7L,
                SourceKind.GIT_REPO,
                "docs",
                "https://runtime.example/docs",
                "COMPANY_INTERNAL",
                "{\"branch\":\"runtime\"}",
                false,
                null)));

        new SourceRegistrar(properties, sources).run(null);

        verify(sources).findByName("docs");
        verify(sources, never()).upsert(any());
    }

    @Test
    void createsAbsentSourceOnce() {
        KbProperties properties = properties("docs", "https://yaml.example/docs");
        when(sources.findByName("docs")).thenReturn(Optional.empty());
        when(sources.upsert(any(SourceRecord.class))).thenReturn(42L);

        new SourceRegistrar(properties, sources).run(null);

        verify(sources, times(1)).upsert(any(SourceRecord.class));
    }

    private static KbProperties properties(String name, String baseUri) {
        KbProperties.SourceDefinition definition = new KbProperties.SourceDefinition();
        definition.setKind(SourceKind.GIT_REPO);
        definition.setName(name);
        definition.setBaseUri(baseUri);
        definition.setLicenseTag("COMPANY_INTERNAL");
        definition.setConfigJson("{\"branch\":\"main\"}");
        definition.setEnabled(true);

        KbProperties properties = new KbProperties();
        properties.getSources().add(definition);
        return properties;
    }
}
