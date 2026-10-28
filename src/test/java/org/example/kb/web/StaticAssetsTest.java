package org.example.kb.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Serves the real classpath resources through Spring MVC's static resource
 * handler. The web slice starts no Derby, no Batch metadata and no server.
 */
@WebMvcTest(controllers = StaticAssetsTest.AssetProbeController.class)
@AutoConfigureMockMvc(addFilters = false)
class StaticAssetsTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void servesTheSharedStylesheetAsCss() throws Exception {
        MvcResult response = mockMvc.perform(get("/assets/app.css"))
                .andExpect(status().isOk())
                .andReturn();

        String contentType = response.getResponse().getContentType();
        assertThat(contentType).isNotNull();
        assertThat(contentType).startsWith("text/css");

        String css = response.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(css).contains("--font-sans:");
        assertThat(css).contains("--font-mono:");
        assertThat(css).contains("prefers-color-scheme: dark");
        assertThat(css).contains("prefers-reduced-motion: reduce");
        assertThat(css).contains(":focus-visible");
        assertThat(css).contains("@media print");
        assertThat(css).contains(".site-header");
        assertThat(css).contains(".metric-card");
        assertThat(css).contains(".lag-bar");
        assertThat(css).contains(".badge-success");
        assertThat(css).contains(".data-table");
        assertThat(css).contains(".form-grid");
        assertThat(css).contains(".btn-primary");
        assertThat(css).contains(".hero-search");
        assertThat(css).contains(".filter-toolbar");
        assertThat(css).contains(".filter-toolbar select");
        assertThat(css).contains(".result-doc-actions");
        assertThat(css).contains(".query-grid");
        assertThat(css).contains(".rank-chip");
        assertThat(css).contains(".result-doc");
        assertThat(css).contains(".doc-layout");
        assertThat(css).contains(".outline-card");
        assertThat(css).contains(".prose");
        assertThat(css).contains(".section-card");
        assertThat(css).contains(".chunk.is-cited");
        assertThat(css).contains(".chunk-anchor");
        assertThat(css).contains(".chunk:target");
        assertThat(css).contains(".code-block");
        assertThat(css).contains(".chunk-list");
        assertThat(css).contains(".pdf-page-link");
        assertThat(css).contains(".pdf-viewer");
        assertThat(css).contains(".pdf-toolbar");
        assertThat(css).contains(".pdf-page-frame");
        assertThat(css).contains(".pdf-page-form");
        assertThat(css).contains(".pdf-page-input");
        assertThat(css).contains(".pdf-stage");
        assertThat(css).contains(".pdf-page-image");
        assertThat(css).contains(".pdf-viewer.is-full");
        assertThat(css).contains("--pdf-zoom");
        assertThat(css).contains("env(safe-area-inset-top");
        assertThat(css).contains(":not(pre) > code");
        assertThat(css).contains("[data-theme=\"dark\"]");
        assertThat(css).contains("@media (max-width: 820px)");
    }

    @Test
    void servesTheProgressiveEnhancementScriptAsJavaScript() throws Exception {
        MvcResult response = mockMvc.perform(get("/assets/app.js"))
                .andExpect(status().isOk())
                .andReturn();

        String contentType = response.getResponse().getContentType();
        assertThat(contentType).isNotNull();
        assertThat(contentType).contains("javascript");

        String js = response.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(js).contains("kb-theme");
        assertThat(js).contains("localStorage");
        assertThat(js).contains("navigator.clipboard");
        assertThat(js).contains("data-theme-toggle");
        assertThat(js).contains("data-nav-toggle");
        assertThat(js).contains("[data-copy]");
        assertThat(js).contains("data-row-href");
        assertThat(js).contains("data-pdf-viewer");
        assertThat(js).contains("data-pdf-page-form");
        assertThat(js).contains("data-pdf-prev");
        assertThat(js).contains("data-pdf-image");
        assertThat(js).contains("data-pdf-zoom");
        assertThat(js).contains("--pdf-zoom");
        assertThat(js).contains("history.replaceState");
        assertThat(js).doesNotContain("onclick=");
    }

    /**
     * Minimal endpoint so {@code @WebMvcTest} has a controller to include; it is
     * not called by the asset tests.
     */
    @RestController
    static class AssetProbeController {

        @GetMapping("/__asset_probe")
        String probe() {
            return "ok";
        }
    }
}
