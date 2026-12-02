package io.github.dkruempe.kb.config;

import java.util.List;
import java.util.stream.Collectors;

import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.store.SourceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Declarative source registration from application.yml. YAML is bootstrap only:
 * a source is created when it does not exist yet. Existing Derby rows are
 * authoritative, so runtime edits to base_uri, license_tag, config_json or
 * enabled survive restarts and YAML changes do not silently reset them.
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
            List<SourceRecord> existing = sources.findAllByName(definition.getName());
            if (!existing.isEmpty()) {
                boolean sameKind = existing.stream()
                        .anyMatch(source -> source.kind() == definition.getKind());
                if (sameKind) {
                    SourceRecord match = existing.stream()
                            .filter(source -> source.kind() == definition.getKind())
                            .findFirst()
                            .orElseThrow();
                    log.info("Source '{}' already exists with kind {} and id {}; keeping the Derby row "
                                    + "as authoritative and ignoring application.yml changes",
                            definition.getName(), definition.getKind(), match.id());
                } else {
                    String existingKinds = existing.stream()
                            .map(source -> source.kind().name())
                            .distinct()
                            .sorted()
                            .collect(Collectors.joining(", "));
                    log.warn("Source '{}' is already used by kind {} and cannot be registered as {}; "
                                    + "skipping application.yml entry. See "
                                    + "docs/OPERATIONS.md#quellen-name-bereinigen",
                            definition.getName(), existingKinds, definition.getKind());
                }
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
