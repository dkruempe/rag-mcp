package io.github.dkruempe.kb.admin;

import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AdminDocumentControllerTest {

    private final AdminDocumentService documents = mock(AdminDocumentService.class);
    private final AdminDocumentController controller = new AdminDocumentController(documents);

    @Test
    void disableStartsAJobAndRedirectsToItsPage() {
        when(documents.setEnabled(9L, false, "admin")).thenReturn(new AdminJob("job",
                AdminJobType.DOCUMENT_STATUS, AdminJobStatus.RUNNING, "{}", "Running", "admin",
                Instant.now(), null, null, null, 0, 0, "items", 0, null, null));
        RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

        assertThat(controller.disable(9L, null, redirect))
                .isEqualTo("redirect:/admin/jobs/job");
    }

    @Test
    void rejectedTransitionRedirectsBackWithAnError() {
        when(documents.setEnabled(9L, true, "admin"))
                .thenThrow(new IllegalArgumentException("only DISABLED documents"));
        RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

        assertThat(controller.enable(9L, null, redirect))
                .isEqualTo("redirect:/admin/documents");
        assertThat(redirect.getFlashAttributes().get("adminError"))
                .isEqualTo("only DISABLED documents");
    }
}
