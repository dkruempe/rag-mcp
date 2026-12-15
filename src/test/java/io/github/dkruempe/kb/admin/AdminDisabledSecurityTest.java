package io.github.dkruempe.kb.admin;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * With the admin UI disabled no admin route may exist, while the public
 * read-only pages and the separately token-protected MCP endpoint still work.
 */
@SpringBootTest(properties = {
        "spring.main.web-application-type=servlet",
        "kb.home=target/admin-disabled-test",
        "kb.db.url=jdbc:h2:mem:admindisabled;DB_CLOSE_DELAY=-1",
        "kb.admin.enabled=false",
        "kb.ui.enabled=false",
        "kb.embedding.enabled=false",
        "kb.mcp.port=0",
        "kb.mcp.token=disabled-token"
})
@AutoConfigureMockMvc
class AdminDisabledSecurityTest {

    @Autowired
    private MockMvc mvc;

    @Test
    void readOnlyPagesAndAssetsRemainPublic() throws Exception {
        mvc.perform(get("/")).andExpect(status().isOk());
        mvc.perform(get("/dashboard")).andExpect(status().isOk());
        mvc.perform(get("/status")).andExpect(status().isOk());
        mvc.perform(get("/search"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"filter-product\"")))
                .andExpect(content().string(containsString(
                        "<option value=\"spring-batch\">Spring Batch</option>")))
                .andExpect(content().string(containsString("rel=\"manifest\"")));
        mvc.perform(get("/assets/app.css")).andExpect(status().isOk());
        mvc.perform(get("/assets/app.js")).andExpect(status().isOk());
        mvc.perform(get("/assets/icon-180.png"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG));
        mvc.perform(get("/assets/manifest.webmanifest"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(
                        MediaType.parseMediaType("application/manifest+json")))
                .andExpect(content().string(containsString("\"start_url\": \"/\"")));
    }

    @Test
    void adminRoutesAreNotMappedAndCannotMutate() throws Exception {
        mvc.perform(get("/admin")).andExpect(status().isNotFound());
        mvc.perform(get("/admin/jobs")).andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/status")).andExpect(status().isNotFound());

        // CSRF stays enabled outside the MCP endpoint even when admin is off.
        mvc.perform(post("/admin/jobs").param("type", "PREFLIGHT"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/admin/backups"))
                .andExpect(status().isForbidden());
    }

    @Test
    void pdfRoutesAllowSameOriginFraming() throws Exception {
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
    void mcpStillRequiresItsBearerToken() throws Exception {
        mvc.perform(post("/mcp").contentType("application/json").content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("Location"));

        // MockMvc does not route the servlet-registered MCP endpoint, so the
        // 404 after the filter accepts the token is expected.
        mvc.perform(post("/mcp")
                        .header("Authorization", "Bearer disabled-token")
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isNotFound())
                .andExpect(header().doesNotExist("Location"));
    }
}
