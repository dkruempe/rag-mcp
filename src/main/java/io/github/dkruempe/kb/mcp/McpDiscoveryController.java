package io.github.dkruempe.kb.mcp;

import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Minimal discovery documents for directory scans. The server uses a bearer
 * token, not OAuth, so these endpoints describe the bearer method and point to
 * the published privacy/terms pages. They do not claim an OAuth authorization
 * server; a real OAuth flow is a separate feature.
 */
@RestController
public class McpDiscoveryController {

    @GetMapping(value = {"/privacy", "/privacy-policy"}, produces = MediaType.TEXT_HTML_VALUE)
    public String privacy() {
        return page("Privacy policy", """
                <p>rag-mcp is a local-first knowledge base. Documents, indexes, logs and
                backups stay under the operator's KB_HOME. The software sends no telemetry.
                Outbound requests occur only during ingestion for configured sources.</p>
                <p>The canonical policy is
                <a href="https://github.com/dkruempe/rag-mcp/blob/main/PRIVACY.md">PRIVACY.md</a>.</p>
                """);
    }

    @GetMapping(value = {"/terms", "/terms-of-service"}, produces = MediaType.TEXT_HTML_VALUE)
    public String terms() {
        return page("Terms of service", """
                <p>rag-mcp is distributed under the Apache License 2.0. It is provided
                without warranty; the operator is responsible for the documents they
                ingest and for access to the service.</p>
                <p>See <a href="https://github.com/dkruempe/rag-mcp/blob/main/LICENSE">LICENSE</a>.</p>
                """);
    }

    @GetMapping(value = "/.well-known/oauth-protected-resource",
            produces = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, Object> protectedResource(HttpServletRequest request) {
        String base = request.getScheme() + "://" + request.getServerName()
                + (request.getServerPort() > 0 ? ":" + request.getServerPort() : "");
        return Map.of(
                "resource", base + "/mcp",
                "resource_name", "rag-mcp",
                "bearer_methods_supported", java.util.List.of("header"));
    }

    private static String page(String title, String body) {
        return "<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
                + "<title>" + title + " — rag-mcp</title></head><body><main>"
                + "<h1>" + title + "</h1>" + body + "</main></body></html>";
    }
}
