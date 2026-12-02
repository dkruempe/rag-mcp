package io.github.dkruempe.kb.ingest.schedule;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dkruempe.kb.config.KbProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;

/**
 * Verifies the opt-in contract at the wiring level: no cron means no scheduler
 * bean and no {@code @EnableScheduling}, so ordinary test and CLI contexts stay
 * unscheduled.
 */
class IngestSchedulerConfigurationTest {

    private final WebApplicationContextRunner runner = new WebApplicationContextRunner()
            .withUserConfiguration(IngestSchedulerConfiguration.class)
            .withBean(KbProperties.class)
            .withBean(IngestScheduleState.class);

    @Test
    void disabledWhenCronPropertyIsAbsent() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(IngestScheduler.class);
        });
    }

    @Test
    void disabledWhenCronPropertyIsEmpty() {
        runner.withPropertyValues("kb.ingest.schedule.cron=")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(IngestScheduler.class);
                });
    }

    @Test
    void enabledAndConfiguredWhenCronPropertyIsSet() {
        runner.withPropertyValues("kb.ingest.schedule.cron=0 0 3 * * *",
                        "kb.ingest.schedule.zone=UTC")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(IngestScheduler.class);
                    IngestScheduleState.Snapshot snapshot =
                            context.getBean(IngestScheduleState.class).snapshot();
                    assertThat(snapshot.enabled()).isTrue();
                    assertThat(snapshot.cron()).isEqualTo("0 0 3 * * *");
                    assertThat(snapshot.nextRun()).isNotNull();
                });
    }
}
