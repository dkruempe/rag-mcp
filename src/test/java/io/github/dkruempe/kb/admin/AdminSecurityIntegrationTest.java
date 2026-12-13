package io.github.dkruempe.kb.admin;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.main.web-application-type=servlet",
        "kb.home=target/admin-security-test",
        "kb.db.url=jdbc:h2:mem:adminsecurity;DB_CLOSE_DELAY=-1",
        "kb.admin.enabled=true",
        "kb.admin.user=admin",
        "kb.admin.password=secret",
        "kb.ui.enabled=false",
        "kb.embedding.enabled=false",
        "kb.mcp.port=0",
        "kb.mcp.token=test-token"
})
@AutoConfigureMockMvc
class AdminSecurityIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Test
    void anonymousAdminRequestRedirectsToLogin() throws Exception {
        mvc.perform(get("/admin"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/login"));
    }

    @Test
    void anonymousAdminApiRequestReturnsJson401() throws Exception {
        mvc.perform(get("/api/admin/status"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("unauthorized")));
    }

    @Test
    void loginPageIsPublic() throws Exception {
        mvc.perform(get("/admin/login"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Security-Policy",
                        "default-src 'self'; img-src 'self' data:; style-src 'self'; "
                                + "script-src 'self'; object-src 'none'; base-uri 'self'; "
                                + "frame-ancestors 'self'; form-action 'self'"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Sign in")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("_csrf")));
    }

    @Test
    void htmlPagesCarryTheStrictCsp() throws Exception {
        mvc.perform(get("/search"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Security-Policy",
                        org.hamcrest.Matchers.containsString("script-src 'self'")))
                .andExpect(header().string("Content-Security-Policy",
                        org.hamcrest.Matchers.not(
                                org.hamcrest.Matchers.containsString("unsafe-inline"))));
    }

    @Test
    void staticAssetsDoNotCarryACsp() throws Exception {
        mvc.perform(get("/assets/app.js"))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Content-Security-Policy"));
        mvc.perform(get("/assets/icon-180.png"))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Content-Security-Policy"));
    }

    @Test
    void anonymousPdfRequestIsNotRedirectedToLogin() throws Exception {
        mvc.perform(get("/document/999/pdf"))
                .andExpect(status().isNotFound())
                .andExpect(header().doesNotExist("Location"));
    }

    @Test
    void anonymousPdfPageRequestIsNotRedirectedToLogin() throws Exception {
        mvc.perform(get("/document/999/pdf/page/1"))
                .andExpect(status().isNotFound())
                .andExpect(header().doesNotExist("Location"));
    }

    @Test
    void pdfRoutesAllowSameOriginFraming() throws Exception {
        // The page-wise viewer embeds /pdf/page/N in a same-origin iframe, so
        // security must send SAMEORIGIN instead of the DENY default.
        mvc.perform(get("/document/999/pdf"))
                .andExpect(status().isNotFound())
                .andExpect(header().string("X-Frame-Options", "SAMEORIGIN"));
        mvc.perform(get("/document/999/pdf/view").param("page", "1"))
                .andExpect(status().isNotFound())
                .andExpect(header().string("X-Frame-Options", "SAMEORIGIN"));
        mvc.perform(get("/search"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Frame-Options", "SAMEORIGIN"));
    }

    @Test
    void loginPageDoesNotReflectQueryParameters() throws Exception {
        String body = mvc.perform(get("/admin/login")
                        .param("error", "<script>alert(1)</script>"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain("<script>alert(1)");
    }

    @Test
    void wrongPasswordDoesNotAuthenticate() throws Exception {
        mvc.perform(post("/admin/login")
                        .with(csrf())
                        .param("username", "admin")
                        .param("password", "wrong"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/login?error"));

        mvc.perform(get("/admin"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/login"));
    }

    @Test
    void successfulLoginAuthenticatesAndRotatesTheSession() throws Exception {
        MockHttpSession session = new MockHttpSession();
        String sessionIdBeforeLogin = session.getId();

        mvc.perform(post("/admin/login")
                        .session(session)
                        .with(csrf())
                        .param("username", "admin")
                        .param("password", "secret"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin"));

        assertThat(session.getId()).isNotEqualTo(sessionIdBeforeLogin);
        mvc.perform(get("/admin").session(session))
                .andExpect(status().isOk());
    }

    @Test
    void authenticatedAdminCanOpenOverview() throws Exception {
        mvc.perform(get("/admin").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Operations")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Start a job")));
    }

    @Test
    void authenticatedAdminCanOpenDocumentsPage() throws Exception {
        mvc.perform(get("/admin/documents").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Documents")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "Add source")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("_csrf")));
    }

    @Test
    void authenticatedAdminCanOpenImportPage() throws Exception {
        mvc.perform(get("/admin/import").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Import backup")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Upload bundle")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "Target database is H2")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "Upload disabled")));
    }

    @Test
    void nonAdminUserIsForbiddenFromAdminAndApi() throws Exception {
        mvc.perform(get("/admin").with(user("bob").roles("USER")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/status").with(user("bob").roles("USER")))
                .andExpect(status().isForbidden());
        mvc.perform(post("/admin/jobs")
                        .with(user("bob").roles("USER"))
                        .with(csrf())
                        .param("type", "PREFLIGHT"))
                .andExpect(status().isForbidden());
    }

    @Test
    void mutatingAdminRequestRequiresCsrf() throws Exception {
        mvc.perform(post("/admin/jobs")
                        .with(user("admin").roles("ADMIN"))
                        .param("type", "PREFLIGHT")
                        .param("limit", "1"))
                .andExpect(status().isForbidden());
    }

    @Test
    void everyAdminPostEndpointRequiresCsrf() throws Exception {
        for (String path : java.util.List.of(
                "/admin/jobs",
                "/admin/jobs/some-id/cancel",
                "/admin/jobs/some-id/retry",
                "/admin/sources",
                "/admin/sources/1/test",
                "/admin/sources/1/ingest",
                "/admin/sources/1/enable",
                "/admin/sources/1/disable",
                "/admin/documents/1/enable",
                "/admin/documents/1/disable",
                "/admin/backups",
                "/admin/backups/some/verify",
                "/admin/import",
                "/admin/import/some-id/pending",
                "/admin/import/some-id/delete",
                "/admin/evals",
                "/api/admin/ranking/profiles",
                "/api/admin/ranking/profiles/reset",
                "/api/admin/ranking/optimize",
                "/api/admin/optimizer/coverage",
                "/api/admin/optimizer/policies",
                "/api/admin/optimizer/policies/reset",
                "/api/admin/optimizer/runs/run-1/apply",
                "/api/admin/optimizer/runs/run-1/discard",
                "/admin/logout")) {
            mvc.perform(post(path).with(user("admin").roles("ADMIN")))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void csrfProtectedMutationIsAccepted() throws Exception {
        mvc.perform(post("/admin/jobs")
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf())
                        .param("type", "PREFLIGHT")
                        .param("limit", "1"))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    void logoutRequiresCsrfAndInvalidatesTheSession() throws Exception {
        MockHttpSession session = new MockHttpSession();
        mvc.perform(post("/admin/login")
                        .session(session)
                        .with(csrf())
                        .param("username", "admin")
                        .param("password", "secret"))
                .andExpect(status().is3xxRedirection());

        mvc.perform(post("/admin/logout").session(session))
                .andExpect(status().isForbidden());

        mvc.perform(post("/admin/logout").session(session).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/login?logout"));

        assertThat(session.isInvalid()).isTrue();
    }

    @Test
    void mcpUsesItsBearerTokenIndependentOfTheAdminSession() throws Exception {
        mvc.perform(post("/mcp")
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("Location"));

        MockHttpSession session = new MockHttpSession();
        mvc.perform(post("/admin/login")
                        .session(session)
                        .with(csrf())
                        .param("username", "admin")
                        .param("password", "secret"))
                .andExpect(status().is3xxRedirection());

        // A valid admin session must not replace the MCP bearer token.
        mvc.perform(post("/mcp")
                        .session(session)
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("Location"));

        // With the bearer token the security chain lets the request through.
        // MockMvc does not dispatch the servlet-registered MCP endpoint, so a
        // 404 here still proves that neither session login nor CSRF blocked it.
        mvc.perform(post("/mcp")
                        .header("Authorization", "Bearer test-token")
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isNotFound())
                .andExpect(header().doesNotExist("Location"));
    }

    @Test
    void unknownJobErrorDoesNotLeakPathsOrStackTraces() throws Exception {
        MvcResult result = mvc.perform(get("/admin/jobs/does-not-exist")
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isNotFound())
                .andReturn();

        String body = result.getResponse().getContentAsString();
        assertThat(body).doesNotContain("Exception", "at org.", "/home/", "java.");
    }

    @Test
    void invalidSourcePostRedirectsBackToTheForm() throws Exception {
        mvc.perform(post("/admin/sources")
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf())
                        .param("kind", "NOT_A_KIND")
                        .param("name", "broken")
                        .param("licenseTag", "COMPANY_INTERNAL")
                        .param("configJson", "{}"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/sources/new"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .flash().attributeExists("adminError"));
    }

    @Test
    void backupVerifyUsesPostRedirectGet() throws Exception {
        mvc.perform(post("/admin/backups/does-not-exist/verify")
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/backups"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .flash().attribute("adminMessage", "Backup not found: does-not-exist"));
    }
}
