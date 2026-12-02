package io.github.dkruempe.kb.config;

import java.util.Map;

import org.springframework.boot.actuate.info.Info;
import org.springframework.boot.actuate.info.InfoContributor;
import org.springframework.stereotype.Component;

/**
 * Exposes the same build identity as {@code kb_health}/{@code kb_stats} under
 * {@code /actuator/info}. Spring Boot's default git contributor only sees
 * {@code git.properties}; this one also carries the worktree dirty marker.
 */
@Component
public class BuildInfoContributor implements InfoContributor {

    @Override
    public void contribute(Info.Builder builder) {
        Map<String, Object> build = BuildInfo.asMap();
        builder.withDetail("build", build);
    }
}
