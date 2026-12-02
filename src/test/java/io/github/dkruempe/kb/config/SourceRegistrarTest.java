package io.github.dkruempe.kb.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.store.SourceRepository;
import org.junit.jupiter.api.Test;

class SourceRegistrarTest {

    private final SourceRepository sources = mock(SourceRepository.class);

    @Test
    void keepsExistingSourceWithTheSameKindAndDoesNotOverwriteYamlChanges() {
        KbProperties properties = properties("docs", "https://yaml.example/docs");
        when(sources.findAllByName("docs")).thenReturn(List.of(new SourceRecord(
                7L,
                SourceKind.GIT_REPO,
                "docs",
                "https://runtime.example/docs",
                "COMPANY_INTERNAL",
                "{\"branch\":\"runtime\"}",
                false,
                null)));

        new SourceRegistrar(properties, sources).run(null);

        verify(sources).findAllByName("docs");
        verify(sources, never()).upsert(any());
    }

    @Test
    void warnsAndSkipsWhenAnotherKindAlreadyUsesTheName() {
        KbProperties properties = properties("docs", "https://yaml.example/docs");
        when(sources.findAllByName("docs")).thenReturn(List.of(new SourceRecord(
                7L,
                SourceKind.PDF_DIR,
                "docs",
                "/runtime/docs",
                "COMPANY_INTERNAL",
                "{}",
                true,
                null)));

        new SourceRegistrar(properties, sources).run(null);

        verify(sources, never()).upsert(any());
    }

    @Test
    void createsAbsentSourceOnce() {
        KbProperties properties = properties("docs", "https://yaml.example/docs");
        when(sources.findAllByName("docs")).thenReturn(List.of());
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
