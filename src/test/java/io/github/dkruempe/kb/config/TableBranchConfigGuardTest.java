package io.github.dkruempe.kb.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class TableBranchConfigGuardTest {

    @Test
    void disablesTheBranchWhenTheLegacyBoostIsSet() {
        KbProperties properties = new KbProperties();
        properties.getSearch().setTableBranchEnabled(true);
        properties.getSearch().setTableBoost(8.0);

        new TableBranchConfigGuard(properties).apply();

        assertThat(properties.getSearch().isTableBranchEnabled()).isFalse();
    }

    @Test
    void leavesTheBranchAloneWithoutTheBoost() {
        KbProperties properties = new KbProperties();
        properties.getSearch().setTableBranchEnabled(true);
        properties.getSearch().setTableBoost(0.0);

        new TableBranchConfigGuard(properties).apply();

        assertThat(properties.getSearch().isTableBranchEnabled()).isTrue();
    }
}
