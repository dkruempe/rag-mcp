package io.github.dkruempe.kb.mcp;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.dkruempe.kb.config.KbProperties;
import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Minimal discovery documents for directory scans. The bearer token is the
 * default authentication method; when the optional OAuth server is enabled the
 * protected-resource document also names the authorization server.
 */
@RestController
public class McpDiscoveryController {

    private final KbProperties properties;

    public McpDiscoveryController(KbProperties properties) {
        this.properties = properties;
    }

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
        String base = baseUrl(request);
        Map<String, Object> document = new LinkedHashMap<>();
        document.put("resource", base + mcpPath());
        document.put("resource_name", "rag-mcp");
        document.put("bearer_methods_supported", List.of("header"));
        if (oauthEnabled()) {
            document.put("authorization_servers", List.of(base));
            document.put("scopes_supported", scopes());
        }
        return document;
    }

    private String mcpPath() {
        if (properties == null || properties.getMcp() == null) {
            return "/mcp";
        }
        String configured = properties.getMcp().getPath();
        return configured == null || configured.isBlank() ? "/mcp" : configured;
    }

    private boolean oauthEnabled() {
        return properties != null && properties.getMcp() != null
                && properties.getMcp().getOauth() != null
                && properties.getMcp().getOauth().isEnabled();
    }

    private List<String> scopes() {
        List<String> configured = properties.getMcp().getOauth().getScopes();
        return configured == null || configured.isEmpty() ? List.of("mcp:read") : configured;
    }

    private String baseUrl(HttpServletRequest request) {
        String configured = properties == null || properties.getMcp() == null
                || properties.getMcp().getOauth() == null
                ? null : properties.getMcp().getOauth().getIssuer();
        if (configured != null && !configured.isBlank()) {
            return configured.strip().replaceAll("/+$", "");
        }
        return request.getScheme() + "://" + request.getServerName()
                + (request.getServerPort() > 0 ? ":" + request.getServerPort() : "");
    }

    private static String page(String title, String body) {
        return "<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
                + "<title>" + title + " — rag-mcp</title></head><body><main>"
                + "<h1>" + title + "</h1>" + body + "</main></body></html>";
    }
}
