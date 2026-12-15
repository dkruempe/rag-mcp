package io.github.dkruempe.kb.admin;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class AdminJobJsonTest {

    private final ObjectMapper mapper = JsonMapper.builder().build();

    @Test
    void serializesDerivedProgressFieldsForTheWebUi() {
        AdminJob running = job(AdminJobStatus.RUNNING, 3, 12);

        String json = mapper.writeValueAsString(running);

        assertThat(json)
                .contains("\"percent\":25")
                .contains("\"running\":true");
    }

    @Test
    void completedJobReportsFullProgressAndNoPolling() {
        AdminJob completed = job(AdminJobStatus.COMPLETED, 5, 44);

        String json = mapper.writeValueAsString(completed);

        assertThat(json)
                .contains("\"percent\":100")
                .contains("\"running\":false");
    }

    private static AdminJob job(AdminJobStatus status, long processed, long total) {
        Instant now = Instant.parse("2026-12-10T00:00:00Z");
        return new AdminJob("job-1", AdminJobType.SOURCE_TEST, status, "{}", "Inspecting",
                "admin", now, now, status.running() ? null : now, 7L, processed, total,
                "documents", 1.5d, 4L, null);
    }
}
