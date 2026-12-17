package io.github.dkruempe.kb.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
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
@Import(StaticAssetConfiguration.class)
@EnableConfigurationProperties(io.github.dkruempe.kb.config.KbProperties.class)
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
        assertThat(css).contains("iOS / PWA");
        assertThat(css).contains("-webkit-text-size-adjust: 100%");
        assertThat(css).contains("-webkit-tap-highlight-color:");
        assertThat(css).contains("overscroll-behavior-y: contain");
        assertThat(css).contains("scroll-padding-top:");
        assertThat(css).contains("env(safe-area-inset-top");
        assertThat(css).contains("env(safe-area-inset-left");
        assertThat(css).contains("env(safe-area-inset-right");
        assertThat(css).contains("env(safe-area-inset-bottom");
        assertThat(css).contains("max(1.25rem, env(safe-area-inset-left");
        assertThat(css).contains("min-height: 44px");
        assertThat(css).contains("font-size: 16px");
        assertThat(css).contains("-webkit-overflow-scrolling: touch");
        assertThat(css).contains("@media (display-mode: standalone)");
        assertThat(css).contains(".status-banner");
        assertThat(css).contains(".status-facts");
        assertThat(css).contains(".details-panel");
        assertThat(css).contains(".admin-shell");
        assertThat(css).contains(".admin-nav-link");
        assertThat(css).contains(".wizard-step");
        assertThat(css).contains(".filter-chip");
        assertThat(css).contains(".answerability");
        assertThat(css).contains("[hidden]");
    }

    @Test
    void servesTheWebAppManifestAsJson() throws Exception {
        MvcResult response = mockMvc.perform(get("/assets/manifest.webmanifest"))
                .andExpect(status().isOk())
                .andReturn();

        String contentType = response.getResponse().getContentType();
        assertThat(contentType).isNotNull();
        assertThat(contentType).contains("json");

        String manifest = response.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(manifest).startsWith("{");
        assertThat(manifest).contains("\"name\": \"kb - local knowledge base\"");
        assertThat(manifest).contains("\"short_name\": \"kb\"");
        assertThat(manifest).contains("\"start_url\": \"/\"");
        assertThat(manifest).contains("\"scope\": \"/\"");
        assertThat(manifest).contains("\"display\": \"standalone\"");
        assertThat(manifest).contains("\"icons\"");
        assertThat(manifest).contains("/assets/icon-192.png");
        assertThat(manifest).contains("/assets/icon-512.png");
        assertThat(manifest).contains("/assets/icon-maskable-512.png");
        assertThat(manifest).contains("\"purpose\": \"maskable\"");
    }

    @Test
    void servesAnOpaqueSquareAppleTouchIcon() throws Exception {
        MvcResult response = mockMvc.perform(get("/assets/icon-180.png"))
                .andExpect(status().isOk())
                .andReturn();

        String contentType = response.getResponse().getContentType();
        assertThat(contentType).isEqualTo("image/png");

        byte[] png = response.getResponse().getContentAsByteArray();
        assertThat(png.length).isGreaterThan(32);
        assertThat(new int[] {
                png[0] & 0xFF, png[1] & 0xFF, png[2] & 0xFF, png[3] & 0xFF,
                png[4] & 0xFF, png[5] & 0xFF, png[6] & 0xFF, png[7] & 0xFF })
                .containsExactly(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A);
        assertThat(new String(png, 12, 4, StandardCharsets.US_ASCII)).isEqualTo("IHDR");

        ByteBuffer header = ByteBuffer.wrap(png, 16, 10);
        assertThat(header.getInt()).isEqualTo(180);
        assertThat(header.getInt()).isEqualTo(180);
        assertThat(header.get() & 0xFF).isEqualTo(8);
        // Color type 2 = truecolor without alpha, so the icon stays opaque.
        assertThat(header.get() & 0xFF).isEqualTo(2);
    }

    @Test
    void servesTheSvgFavicon() throws Exception {
        MvcResult response = mockMvc.perform(get("/assets/favicon.svg"))
                .andExpect(status().isOk())
                .andReturn();

        String contentType = response.getResponse().getContentType();
        assertThat(contentType).isNotNull();
        assertThat(contentType).contains("svg");

        String svg = response.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(svg).startsWith("<svg");
        assertThat(svg).contains("viewBox=\"0 0 32 32\"");
        assertThat(svg).contains("#1d4ed8");
        assertThat(svg).contains(">kb</text>");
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
        assertThat(js).contains("startPoller");
        assertThat(js).contains("visibilitychange");
        assertThat(js).contains("data-source-kind");
        assertThat(js).contains("data-confirm-form");
        assertThat(js).contains("data-job-launcher");
        assertThat(js).contains("data-config-json");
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
