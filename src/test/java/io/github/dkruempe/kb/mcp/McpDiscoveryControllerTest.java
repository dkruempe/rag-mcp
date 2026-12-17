package io.github.dkruempe.kb.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import io.github.dkruempe.kb.config.KbProperties;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class McpDiscoveryControllerTest {

    @Test
    void advertisesTheConfiguredMcpPath() {
        KbProperties properties = new KbProperties();
        properties.getMcp().setPath("custom/mcp/");
        McpDiscoveryController controller = new McpDiscoveryController(properties);

        Map<String, Object> document = controller.protectedResource(request());

        assertThat(document.get("resource")).isEqualTo("https://kb.example/custom/mcp");
    }

    @Test
    void defaultsToTheStandardMcpPath() {
        McpDiscoveryController controller = new McpDiscoveryController(new KbProperties());

        assertThat(controller.protectedResource(request()).get("resource"))
                .isEqualTo("https://kb.example/mcp");
    }

    private static MockHttpServletRequest request() {
        MockHttpServletRequest request =
                new MockHttpServletRequest("GET", "/.well-known/oauth-protected-resource");
        request.setScheme("https");
        request.setServerName("kb.example");
        request.setServerPort(-1);
        return request;
    }
}
