package org.example.kb.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class BuildInfoTest {

    @Test
    void exposesAStableBuildMapWithoutRequiringGitAtRuntime() {
        assertThat(BuildInfo.commit()).isNotBlank();
        assertThat(BuildInfo.builtAt()).isNotBlank();
        assertThat(BuildInfo.branch()).isNotBlank();
        assertThat(BuildInfo.asMap())
                .containsKeys("build_sha", "build_dirty", "build_time", "build_branch");
    }
}
