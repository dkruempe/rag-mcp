package io.github.dkruempe.kb.ingest.schedule;

import java.time.Clock;
import java.time.Duration;

import io.github.dkruempe.kb.admin.AdminJobService;
import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.mcp.AdminIngestService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Wires the opt-in ingest scheduler. Both the {@link IngestScheduler} bean and
 * {@link EnableScheduling} only exist when {@code kb.ingest.schedule.cron} is
 * non-empty, so a normal test context (and every CLI mode) stays completely
 * unscheduled. The scheduler is deliberately bound to a servlet context: only
 * {@code serve} owns a long-lived JVM for a {@code KB_HOME}.
 *
 * <p>All knobs are read with {@code @Value} defaults so the merge-hotspot
 * {@code application.yml} and {@code KbProperties} stay untouched:</p>
 * <ul>
 *   <li>{@code kb.ingest.schedule.cron} - Spring cron; empty (default) disables.</li>
 *   <li>{@code kb.ingest.schedule.zone} - cron zone, default {@code UTC}.</li>
 *   <li>{@code kb.ingest.schedule.max-runtime-minutes} - hard cap, default 120.</li>
 * </ul>
 */
@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnExpression("'${kb.ingest.schedule.cron:}'.trim() != ''")
@EnableScheduling
public class IngestSchedulerConfiguration {

    static final long DEFAULT_MAX_RUNTIME_MINUTES = 120L;

    @Bean
    public IngestScheduler ingestScheduler(ObjectProvider<AdminJobService> jobs,
            ObjectProvider<AdminIngestService> ingest, IngestScheduleState state,
            KbProperties properties,
            @Value("${kb.ingest.schedule.cron:}") String cron,
            @Value("${kb.ingest.schedule.zone:UTC}") String zone,
            @Value("${kb.ingest.schedule.max-runtime-minutes:120}") long maxRuntimeMinutes) {
        long minutes = maxRuntimeMinutes <= 0 ? DEFAULT_MAX_RUNTIME_MINUTES : maxRuntimeMinutes;
        return new IngestScheduler(jobs.getIfAvailable(), ingest.getIfAvailable(), state,
                properties, Clock.systemUTC(), cron, zone, Duration.ofMinutes(minutes),
                Duration.ofSeconds(1));
    }
}
