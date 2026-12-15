package io.github.dkruempe.kb.admin;

import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdminSourceControllerTest {

    private final AdminSourceService sources = mock(AdminSourceService.class);
    private final AdminAudit audit = mock(AdminAudit.class);
    private final AdminSourceController controller = new AdminSourceController(sources, audit);

    @Test
    void validationErrorRedirectsBackToTheFormWithAFlashMessage() {
        when(sources.save(any(), any(AdminSourceService.Form.class)))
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
    void successfulSaveRedirectsToTheNewSourceAndPassesStructuredFields() {
        when(sources.save(isNull(), any(AdminSourceService.Form.class)))
                .thenReturn(new SourceRecord(42L, SourceKind.PDF_DIR, "docs",
                        "/documents/db2", "COMPANY_INTERNAL", "{}", true, null));
        RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

        String view = controller.save(Map.of(
                "kind", "PDF_DIR",
                "name", "docs",
                "baseUri", "/documents/db2",
                "licenseTag", "COMPANY_INTERNAL",
                "product", "db2",
                "version", "11.5",
                "lang", "en",
                "recursive", "true",
                "enabled", "true"), null, redirect);

        assertThat(view).isEqualTo("redirect:/admin/sources/42");
        assertThat(redirect.getFlashAttributes().get("adminMessage"))
                .isEqualTo("Source saved. Next: run a bounded preflight, then start the ingest.");
        verify(sources).save(isNull(), eq(new AdminSourceService.Form(
                "PDF_DIR", "docs", "/documents/db2", "COMPANY_INTERNAL",
                "db2", "11.5", "en", true, null, true)));
    }

    @Test
    void disableEndpointUpdatesTheSourceAndIsAudited() {
        when(sources.setEnabled(7L, false)).thenReturn(new SourceRecord(7L,
                SourceKind.PDF_DIR, "docs", "/documents/db2", "COMPANY_INTERNAL", "{}",
                false, Instant.now()));
        RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

        String view = controller.disable(7L, null, redirect);

        assertThat(view).isEqualTo("redirect:/admin/sources");
        assertThat(redirect.getFlashAttributes().get("adminMessage"))
                .isEqualTo("Source disabled.");
        verify(audit).record("admin", "source.disable", "docs", "SAVED");
    }
}
