package org.example.kb.config;

import java.util.List;

import org.example.kb.domain.SourceRecord;
import org.example.kb.store.SourceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Declarative source registration from application.yml. Sources remain rows in
 * Derby; YAML is only the bootstrap/declaration convenience and is idempotent.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class SourceRegistrar implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SourceRegistrar.class);

    private final KbProperties properties;
    private final SourceRepository sources;

    public SourceRegistrar(KbProperties properties, SourceRepository sources) {
        this.properties = properties;
        this.sources = sources;
    }

    @Override
    public void run(ApplicationArguments args) {
        List<KbProperties.SourceDefinition> definitions = properties.getSources();
        for (KbProperties.SourceDefinition definition : definitions) {
            if (definition.getKind() == null || definition.getName() == null
                    || definition.getName().isBlank()) {
                log.warn("Skipping invalid kb.sources entry: kind and name are required");
                continue;
            }
            long id = sources.upsert(new SourceRecord(
                    0L,
                    definition.getKind(),
                    definition.getName(),
                    definition.getBaseUri(),
                    definition.getLicenseTag(),
                    definition.getConfigJson(),
                    definition.isEnabled(),
                    null));
            log.info("Registered source '{}' ({}) with id {}", definition.getName(), definition.getKind(), id);
        }
    }
}
