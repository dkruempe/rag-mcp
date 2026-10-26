package org.example.kb.admin;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.main.web-application-type=servlet",
        "kb.home=target/admin-security-test",
        "kb.db.url=jdbc:h2:mem:adminsecurity;DB_CLOSE_DELAY=-1",
        "kb.admin.enabled=true",
        "kb.admin.user=admin",
        "kb.admin.password=secret",
        "kb.embedding.enabled=false",
        "kb.mcp.port=0"
})
@AutoConfigureMockMvc
class AdminSecurityIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Test
    void anonymousAdminRequestRedirectsToLogin() throws Exception {
        mvc.perform(get("/admin"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("**/admin/login"));
    }

    @Test
    void loginPageIsPublic() throws Exception {
        mvc.perform(get("/admin/login"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Sign in")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("_csrf")));
    }

    @Test
    void authenticatedAdminCanOpenOverview() throws Exception {
        mvc.perform(get("/admin").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Operations")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Start a job")));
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
    void csrfProtectedMutationIsAccepted() throws Exception {
        mvc.perform(post("/admin/jobs")
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf())
                        .param("type", "PREFLIGHT")
                        .param("limit", "1"))
                .andExpect(status().is3xxRedirection());
    }
}
