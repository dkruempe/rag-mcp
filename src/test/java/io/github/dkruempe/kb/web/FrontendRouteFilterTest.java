package io.github.dkruempe.kb.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.core.io.ClassPathResource;
import org.springframework.web.bind.annotation.RestController;

class FrontendRouteFilterTest {

    @Test
    void recognisesClientRoutesButNotAssetsOrOtherAreas() {
        assertThat(FrontendRouteFilter.isClientRoute("/ui")).isTrue();
        assertThat(FrontendRouteFilter.isClientRoute("/ui/")).isTrue();
        assertThat(FrontendRouteFilter.isClientRoute("/ui/components")).isTrue();
        assertThat(FrontendRouteFilter.isClientRoute("/ui/admin/jobs/42")).isTrue();

        assertThat(FrontendRouteFilter.isClientRoute("/ui/assets/index-abc.js")).isFalse();
        assertThat(FrontendRouteFilter.isClientRoute("/ui/index.html")).isFalse();
        assertThat(FrontendRouteFilter.isClientRoute("/ui/favicon.ico")).isFalse();
        assertThat(FrontendRouteFilter.isClientRoute("/admin")).isFalse();
        assertThat(FrontendRouteFilter.isClientRoute("/api/dashboard/progress")).isFalse();
    }

    @Test
    void recognisesReactRoutesAndKeepsTechnicalEndpointsOut() {
        assertThat(FrontendRouteFilter.isUiRoute("/")).isTrue();
        assertThat(FrontendRouteFilter.isUiRoute("/search")).isTrue();
        assertThat(FrontendRouteFilter.isUiRoute("/help")).isTrue();
        assertThat(FrontendRouteFilter.isUiRoute("/admin")).isTrue();
        assertThat(FrontendRouteFilter.isUiRoute("/admin/sources/1")).isTrue();
        assertThat(FrontendRouteFilter.isUiRoute("/document/113")).isTrue();
        assertThat(FrontendRouteFilter.isUiRoute("/document/113/source")).isTrue();
        assertThat(FrontendRouteFilter.isUiRoute("/document/113/pdf/view")).isTrue();

        assertThat(FrontendRouteFilter.isUiRoute("/api/search")).isFalse();
        assertThat(FrontendRouteFilter.isUiRoute("/actuator/health")).isFalse();
        assertThat(FrontendRouteFilter.isUiRoute("/document/113/pdf")).isFalse();
        assertThat(FrontendRouteFilter.isUiRoute("/document/113/pdf/page/1")).isFalse();
        assertThat(FrontendRouteFilter.isUiRoute("/document/113/asset")).isFalse();
        assertThat(FrontendRouteFilter.isUiRoute("/document/113/source/raw")).isFalse();
    }


    @Test
    void fallsBackToTheSpaForUnknownExtensionlessRoutes() {
        assertThat(FrontendRouteFilter.isFallbackUiPath("/does-not-exist")).isTrue();
        assertThat(FrontendRouteFilter.isFallbackUiPath("/admin/unknown")).isTrue();
        assertThat(FrontendRouteFilter.isFallbackUiPath("/document/1/unknown")).isTrue();

        assertThat(FrontendRouteFilter.isFallbackUiPath("/api/unknown")).isFalse();
        assertThat(FrontendRouteFilter.isFallbackUiPath("/mcp")).isFalse();
        assertThat(FrontendRouteFilter.isFallbackUiPath("/actuator/health")).isFalse();
        assertThat(FrontendRouteFilter.isFallbackUiPath("/live")).isFalse();
        assertThat(FrontendRouteFilter.isFallbackUiPath("/ready")).isFalse();
        assertThat(FrontendRouteFilter.isFallbackUiPath("/ui/assets/app.js")).isFalse();
        assertThat(FrontendRouteFilter.isFallbackUiPath("/favicon.ico")).isFalse();
        assertThat(FrontendRouteFilter.isFallbackUiPath("/document/1/pdf")).isFalse();
        assertThat(FrontendRouteFilter.isFallbackUiPath("/document/1/pdf/page/2")).isFalse();
        assertThat(FrontendRouteFilter.isFallbackUiPath("/document/1/pdf/page/2/image")).isFalse();
        assertThat(FrontendRouteFilter.isFallbackUiPath("/document/1/source/raw")).isFalse();
        assertThat(FrontendRouteFilter.isFallbackUiPath("/document/1/asset")).isFalse();
    }

    @Test
    void customMcpPathIsKeptOutOfTheSpaFallback() throws Exception {
        assertThat(FrontendRouteFilter.isFallbackUiPath("/custom", "/custom")).isFalse();
        assertThat(FrontendRouteFilter.isFallbackUiPath("/custom/extra", "/custom")).isFalse();
        // The hardcoded default no longer shields a custom path; it only applies to /mcp.
        assertThat(FrontendRouteFilter.isFallbackUiPath("/mcp", "/custom")).isTrue();

        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new IndexProbeController())
                .addFilters(new FrontendRouteFilter(
                        new ClassPathResource("static/assets/app.css"), "/custom"))
                .build();

        MvcResult result = mockMvc.perform(get("/custom")).andReturn();
        assertThat(result.getResponse().getForwardedUrl()).isNull();
    }

    @Test
    void unknownRouteRendersTheSpaWithA404Status() throws Exception {
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new IndexProbeController())
                .addFilters(new FrontendRouteFilter(new ClassPathResource("static/assets/app.css")))
                .build();

        MvcResult result = mockMvc.perform(get("/does-not-exist")).andReturn();

        assertThat(result.getResponse().getForwardedUrl()).isEqualTo("/ui/index.html");
        assertThat(result.getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    void forwardsClientRoutesToTheBuiltIndex() throws Exception {
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new IndexProbeController())
                .addFilters(new FrontendRouteFilter(new ClassPathResource("static/assets/app.css")))
                .build();

        MvcResult result = mockMvc.perform(get("/ui/components"))
                .andReturn();

        assertThat(result.getResponse().getForwardedUrl()).isEqualTo("/ui/index.html");
    }

    @Test
    void doesNotForwardAssetRequests() throws Exception {
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new IndexProbeController())
                .addFilters(new FrontendRouteFilter(new ClassPathResource("static/assets/app.css")))
                .build();

        MvcResult result = mockMvc.perform(get("/ui/assets/app.js"))
                .andReturn();

        assertThat(result.getResponse().getForwardedUrl()).isNull();
    }

    @Test
    void doesNotForwardWhenTheReactBundleIsMissing() throws Exception {
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new IndexProbeController())
                .addFilters(new FrontendRouteFilter(new ClassPathResource("missing-ui/index.html")))
                .build();

        MvcResult result = mockMvc.perform(get("/search"))
                .andReturn();

        assertThat(result.getResponse().getForwardedUrl()).isNull();
    }

    @RestController
    static class IndexProbeController {

        @GetMapping("/ui/index.html")
        String index() {
            return "index";
        }
    }
}
