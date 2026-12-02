package io.github.dkruempe.kb.config;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Refuses to stack the legacy table score multiplier with the structural table
 * branch. The branch is the replacement; a deployment that still sets
 * {@code KB_SEARCH_TABLE_BOOST>0} is almost certainly a leftover from the
 * previous configuration, so the branch is disabled and a WARN is logged.
 */
@Component
public class TableBranchConfigGuard {

    private static final Logger log = LoggerFactory.getLogger(TableBranchConfigGuard.class);

    private final KbProperties properties;

    public TableBranchConfigGuard(KbProperties properties) {
        this.properties = properties;
    }

    @PostConstruct
    public void apply() {
        if (properties.getSearch().isTableBranchEnabled()
                && properties.getSearch().getTableBoost() > 0.0) {
            log.warn("Table branch disabled: KB_SEARCH_TABLE_BOOST={} is set; "
                    + "unset the legacy table boost before enabling the branch",
                    properties.getSearch().getTableBoost());
            properties.getSearch().setTableBranchEnabled(false);
        }
    }
}
