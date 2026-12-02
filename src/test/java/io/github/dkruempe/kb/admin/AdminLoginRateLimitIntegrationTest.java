package io.github.dkruempe.kb.admin;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.main.web-application-type=servlet",
        "kb.home=target/admin-rate-limit-test",
        "kb.db.url=jdbc:h2:mem:adminratelimit;DB_CLOSE_DELAY=-1",
        "kb.admin.enabled=true",
        "kb.admin.user=admin",
        "kb.admin.password=secret",
        "kb.embedding.enabled=false",
        "kb.mcp.port=0",
        "kb.mcp.token=test-token"
})
@AutoConfigureMockMvc
class AdminLoginRateLimitIntegrationTest {

    private static final String REMOTE = "198.51.100.23";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private LoginRateLimiter limiter;

    @BeforeEach
    void resetLimiters() {
        limiter.clear();
    }

    @Test
    void sixthAttemptIsRejectedEvenWithTheCorrectPassword() throws Exception {
        for (int attempt = 1; attempt <= LoginRateLimiter.MAX_FAILURES; attempt++) {
            mvc.perform(login(REMOTE, "admin", "wrong").with(csrf()))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/admin/login?error"));
        }

        mvc.perform(login(REMOTE, "admin", "secret").with(csrf()))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", matchesPattern("\\d+")))
                .andExpect(content().string(containsString("Too many failed sign-in attempts")))
                .andExpect(content().string(not(containsString("secret"))));

        // The blocked request must not create an authenticated session.
        mvc.perform(get("/admin"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("**/admin/login"));
    }

    @Test
    void successfulLoginClearsTheFailureCounter() throws Exception {
        for (int attempt = 1; attempt <= LoginRateLimiter.MAX_FAILURES - 1; attempt++) {
            mvc.perform(login(REMOTE, "admin", "wrong").with(csrf()))
                    .andExpect(status().is3xxRedirection());
        }

        mvc.perform(login(REMOTE, "admin", "secret").with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin"));

        // Four more failures start from zero; the next correct login must pass.
        for (int attempt = 1; attempt <= LoginRateLimiter.MAX_FAILURES - 1; attempt++) {
            mvc.perform(login(REMOTE, "admin", "wrong").with(csrf()))
                    .andExpect(status().is3xxRedirection());
        }
        mvc.perform(login(REMOTE, "admin", "secret").with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin"));
    }

    @Test
    void lockoutIsScopedToTheRemoteAddress() throws Exception {
        for (int attempt = 1; attempt <= LoginRateLimiter.MAX_FAILURES; attempt++) {
            mvc.perform(login(REMOTE, "admin", "wrong").with(csrf()))
                    .andExpect(status().is3xxRedirection());
        }

        mvc.perform(login("203.0.113.77", "admin", "secret").with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin"));
    }

    private static MockHttpServletRequestBuilder login(String remoteAddress, String username,
            String password) {
        return post("/admin/login")
                .with(request -> {
                    request.setRemoteAddr(remoteAddress);
                    return request;
                })
                .param("username", username)
                .param("password", password);
    }
}
