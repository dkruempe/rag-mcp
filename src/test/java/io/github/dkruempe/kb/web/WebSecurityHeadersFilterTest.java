package io.github.dkruempe.kb.web;

import java.nio.charset.StandardCharsets;

import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class WebSecurityHeadersFilterTest {

    private final WebSecurityHeadersFilter filter = new WebSecurityHeadersFilter();

    @Test
    void addsTheStrictPolicyToHtmlResponses() throws Exception {
        MockHttpServletResponse response = run("text/html;charset=UTF-8", "<html></html>");

        assertThat(response.getHeader(WebSecurityHeadersFilter.CSP_HEADER))
                .isEqualTo(WebSecurityHeadersFilter.CONTENT_SECURITY_POLICY);
        assertThat(response.getHeader(WebSecurityHeadersFilter.CSP_HEADER))
                .contains("default-src 'self'")
                .contains("img-src 'self' data:")
                .contains("style-src 'self';")
                .contains("script-src 'self';")
                .contains("object-src 'none'")
                .contains("base-uri 'self'")
                .contains("frame-ancestors 'self'")
                .doesNotContain("unsafe-inline", "unsafe-eval");
        assertThat(response.getHeader("Referrer-Policy")).isEqualTo("same-origin");
    }

    @Test
    void addsThePolicyForXhtmlResponses() throws Exception {
        MockHttpServletResponse response = run("application/xhtml+xml", "<html></html>");

        assertThat(response.getHeader(WebSecurityHeadersFilter.CSP_HEADER))
                .isEqualTo(WebSecurityHeadersFilter.CONTENT_SECURITY_POLICY);
    }

    @Test
    void leavesNonHtmlResponsesWithoutACsp() throws Exception {
        MockHttpServletResponse json = run("application/json", "{}");
        MockHttpServletResponse pdf = run("application/pdf", "%PDF");

        assertThat(json.getHeader(WebSecurityHeadersFilter.CSP_HEADER)).isNull();
        assertThat(pdf.getHeader(WebSecurityHeadersFilter.CSP_HEADER)).isNull();
        assertThat(json.getHeader("Referrer-Policy")).isEqualTo("same-origin");
    }

    @Test
    void preservesAPolicySetByTheHandler() throws Exception {
        MockHttpServletResponse response = runWithHandler("text/html", (response1) -> {
            response1.setHeader(WebSecurityHeadersFilter.CSP_HEADER, "default-src 'none'");
            response1.getWriter().write("<html></html>");
        });

        assertThat(response.getHeader(WebSecurityHeadersFilter.CSP_HEADER))
                .isEqualTo("default-src 'none'");
    }

    @Test
    void resetAllowsThePolicyToBeAppliedAgain() throws Exception {
        MockHttpServletResponse response = runWithHandler("text/html", (response1) -> {
            response1.setContentType("text/html");
            response1.reset();
            response1.setContentType("text/html;charset=UTF-8");
            response1.getWriter().write("<html></html>");
        });

        assertThat(response.getHeader(WebSecurityHeadersFilter.CSP_HEADER))
                .isEqualTo(WebSecurityHeadersFilter.CONTENT_SECURITY_POLICY);
    }

    private MockHttpServletResponse run(String contentType, String body) throws Exception {
        return runWithHandler(contentType, (response) -> {
            response.getWriter().write(body);
        });
    }

    private MockHttpServletResponse runWithHandler(String contentType, Handler handler)
            throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/test");
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, (servletRequest, servletResponse) -> {
            HttpServletResponse http = (HttpServletResponse) servletResponse;
            http.setContentType(contentType);
            handler.handle(http);
        });
        assertThat(response.getContentAsString(StandardCharsets.UTF_8)).isNotNull();
        return response;
    }

    @FunctionalInterface
    private interface Handler {
        void handle(HttpServletResponse response) throws java.io.IOException,
                jakarta.servlet.ServletException;
    }
}
