package io.github.dkruempe.kb.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class BuildInfoTest {

    @Test
    void exposesAStableBuildMapWithoutRequiringGitAtRuntime() {
        assertThat(BuildInfo.commit()).matches("[0-9a-fA-F]{7,40}|unknown");
        assertThat(BuildInfo.builtAt()).isNotBlank();
        assertThat(BuildInfo.branch()).isNotBlank().doesNotContain("fatal:");
        assertThat(BuildInfo.branch()).doesNotContain("not a git repository");
        assertThat(BuildInfo.asMap())
                .containsKeys("build_sha", "build_dirty", "build_time", "build_branch");
    }

    @Test
    void exposesTheVersionOfThePackagedBuildOrNothing() {
        // Outside a packaged build (plain target/classes) there is no version;
        // MCP, eval and snapshot code pass their own fallback.
        assertThat(BuildInfo.version()).satisfiesAnyOf(
                version -> assertThat(version).isNull(),
                version -> assertThat(version).isNotBlank().doesNotContain(" "));
    }
}
