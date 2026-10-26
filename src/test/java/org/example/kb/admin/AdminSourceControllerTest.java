package org.example.kb.admin;

import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdminSourceControllerTest {

    private final AdminSourceService sources = mock(AdminSourceService.class);
    private final AdminAudit audit = mock(AdminAudit.class);
    private final AdminSourceController controller = new AdminSourceController(sources, audit);

    @Test
    void validationErrorRedirectsBackToTheFormWithAFlashMessage() {
        when(sources.save(any(), any(), any(), any(), any(), any(), anyBoolean()))
                .thenThrow(new IllegalArgumentException("name is required"));
        RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

        String view = controller.save(
                Map.of("name", "docs", "_csrf", "submitted-token"), null, redirect);

        assertThat(view).isEqualTo("redirect:/admin/sources/new");
        assertThat(redirect.getFlashAttributes().get("adminError"))
                .isEqualTo("name is required");
        assertThat(redirect.getFlashAttributes().toString()).doesNotContain("submitted-token");
        verify(audit).record("admin", "source.save", "docs", "FAILED");
    }

    @Test
    void successfulSaveRedirectsToListAndIsAudited() {
        RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

        String view = controller.save(
                Map.of("kind", "HTML_DIR", "name", "docs", "licenseTag", "COMPANY_INTERNAL"),
                null, redirect);

        assertThat(view).isEqualTo("redirect:/admin/sources");
        assertThat(redirect.getFlashAttributes().get("adminMessage"))
                .isEqualTo("Source saved.");
        verify(sources).save(null, "HTML_DIR", "docs", null,
                "COMPANY_INTERNAL", null, false);
    }
}
