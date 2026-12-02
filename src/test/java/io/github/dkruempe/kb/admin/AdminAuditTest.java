package io.github.dkruempe.kb.admin;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import static org.assertj.core.api.Assertions.assertThat;

class AdminAuditTest {

    private final Logger logger = (Logger) LoggerFactory.getLogger("kb.admin.audit");
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    @BeforeEach
    void attach() {
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void detach() {
        logger.detachAppender(appender);
    }

    @Test
    void redactsControlCharactersAndEscapesQuotes() {
        new AdminAudit().record("admin\nforged\u2028name", "job.start",
                "x\" target=\"forged", "STARTED");

        String message = onlyMessage();

        assertThat(message).doesNotContain("\n", "\r", "\u2028");
        assertThat(message).contains("user=\"admin_forged_name\"");
        assertThat(message).contains("\\\"");
    }

    @Test
    void redactsCredentialLikeValues() {
        new AdminAudit().record("admin", "job.start",
                "source=x password=hunter2 token=super-secret "
                        + "authorization=Bearer abc123", "STARTED");

        String message = onlyMessage();

        assertThat(message).doesNotContain("hunter2", "super-secret", "abc123");
        assertThat(message).contains("password=[REDACTED]", "token=[REDACTED]",
                "authorization=[REDACTED]");
    }

    @Test
    void rendersMissingValuesAsDashes() {
        new AdminAudit().record(null, " ", null, "");

        assertThat(onlyMessage())
                .contains("action=- result=- user=\"-\" target=\"-\"");
    }

    private String onlyMessage() {
        assertThat(appender.list).hasSize(1);
        return appender.list.get(0).getFormattedMessage();
    }
}
