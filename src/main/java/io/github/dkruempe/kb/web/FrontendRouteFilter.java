package io.github.dkruempe.kb.web;

import java.io.IOException;

import io.github.dkruempe.kb.config.KbProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Serves the React single-page application at the user-facing routes.
 *
 * <p>The built {@code index.html} and its hashed assets are ordinary classpath
 * resources. Client-side routes such as {@code /search} or {@code /admin/sources}
 * have no file on disk, so this filter forwards the UI GETs to
 * {@code /ui/index.html}. Technical endpoints, APIs, assets and raw PDF/source
 * bytes keep flowing through their Spring handlers.</p>
 */
@Component
@ConditionalOnProperty(name = "kb.ui.enabled", havingValue = "true", matchIfMissing = true)
public class FrontendRouteFilter extends OncePerRequestFilter {

    static final String APP_ROOT = "/ui";
    static final String APP_INDEX = "/ui/index.html";

    private final Resource appIndex;
    private final String mcpPath;

    public FrontendRouteFilter() {
        this(new ClassPathResource("static/ui/index.html"), "/mcp");
    }

    @Autowired
    public FrontendRouteFilter(KbProperties properties) {
        this(new ClassPathResource("static/ui/index.html"), mcpPath(properties));
    }

    FrontendRouteFilter(Resource appIndex) {
        this(appIndex, "/mcp");
    }

    FrontendRouteFilter(Resource appIndex, String mcpPath) {
        this.appIndex = appIndex;
        this.mcpPath = mcpPath;
    }

    private static String mcpPath(KbProperties properties) {
        if (properties == null || properties.getMcp() == null) {
            return "/mcp";
        }
        String path = properties.getMcp().getPath();
        return path == null || path.isBlank() ? "/mcp" : path;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        String path = requestPath(request);
        if (appIndex != null && !appIndex.exists()) {
            // A jar built without -Pfrontend has no React bundle. Fall back to
            // the legacy controllers instead of returning 404 for every page.
            filterChain.doFilter(request, response);
            return;
        }
        if ("GET".equals(request.getMethod())) {
            if (isUiRoute(path)) {
                request.getRequestDispatcher(APP_INDEX).forward(request, response);
                return;
            }
            if (isFallbackUiPath(path, mcpPath)) {
                // The client router owns this URL but no page matches it. The
                // SPA renders a designed 404 page; the status stays 404 so
                // crawlers, logs and tests see the truth.
                response.setStatus(HttpServletResponse.SC_NOT_FOUND);
                request.getRequestDispatcher(APP_INDEX).forward(request, response);
                return;
            }
        }
        filterChain.doFilter(request, response);
    }

    /**
     * True for {@code /ui}, {@code /ui/} and extension-less paths below
     * {@code /ui/}. The asset directory and file-like paths are excluded so the
     * static resource handler stays authoritative.
     */

    /**
     * True for every user-facing route that the React router owns. Technical
     * endpoints (PDF bytes, raw source, assets, APIs, MCP, OAuth, actuator) are
     * deliberately excluded.
     */
    static boolean isUiRoute(String path) {
        if (isClientRoute(path)) {
            return true;
        }
        if (path == null) {
            return false;
        }
        if (path.equals("/") || path.equals("/dashboard") || path.equals("/search")
                || path.equals("/documents") || path.equals("/status") || path.equals("/help")
                || path.equals("/admin") || path.startsWith("/admin/")) {
            return true;
        }
        if (!path.startsWith("/document/")) {
            return false;
        }
        String[] parts = path.split("/");
        // "", "document", id, optional "source" or "pdf", optional "view"
        if (parts.length == 3) {
            return !parts[2].isBlank();
        }
        if (parts.length == 4) {
            return "source".equals(parts[3]);
        }
        return parts.length == 5 && "pdf".equals(parts[3]) && "view".equals(parts[4]);
    }

    static boolean isClientRoute(String path) {
        if (path == null) {
            return false;
        }
        if (APP_ROOT.equals(path) || (APP_ROOT + "/").equals(path)) {
            return true;
        }
        if (!path.startsWith(APP_ROOT + "/")) {
            return false;
        }
        String relative = path.substring(APP_ROOT.length() + 1);
        if (relative.isEmpty() || relative.startsWith("assets/")) {
            return false;
        }
        int lastSlash = relative.lastIndexOf('/');
        return relative.indexOf('.', lastSlash + 1) < 0;
    }


    /**
     * True for an extension-less GET path that is not a technical endpoint.
     * Those are client-side routes the SPA must resolve (and render as its own
     * 404 page when they do not match). Assets, API/MCP/OAuth/actuator traffic,
     * security endpoints and file-like paths keep their server handling.
     */
    static boolean isFallbackUiPath(String path) {
        return isFallbackUiPath(path, "/mcp");
    }

    static boolean isFallbackUiPath(String path, String mcpPath) {
        if (path == null || path.isEmpty() || !path.startsWith("/")) {
            return false;
        }
        String configuredMcp = mcpPath == null || mcpPath.isBlank() ? "/mcp" : mcpPath;
        if (path.startsWith("/api/") || path.equals("/api")
                || path.equals(configuredMcp) || path.startsWith(configuredMcp + "/")
                || path.equals("/oauth") || path.startsWith("/oauth/")
                || path.equals("/actuator") || path.startsWith("/actuator/")
                || path.equals("/live") || path.equals("/ready")
                || path.startsWith("/assets/") || path.startsWith("/ui/assets/")
                || path.equals("/error") || path.startsWith("/error/")
                || path.equals("/login") || path.equals("/logout")
                || path.equals("/favicon.ico") || path.startsWith("/.well-known/")) {
            return false;
        }
        if (isTechnicalDocumentPath(path)) {
            return false;
        }
        int lastSlash = path.lastIndexOf('/');
        return path.indexOf('.', lastSlash + 1) < 0;
    }

    /** PDF bytes, extracted page PDFs/images and raw source stay out of the SPA. */
    static boolean isTechnicalDocumentPath(String path) {
        String[] parts = path.split("/");
        if (parts.length < 3 || !"document".equals(parts[1])) {
            return false;
        }
        if (parts.length == 4) {
            return "pdf".equals(parts[3]) || "asset".equals(parts[3]);
        }
        if (parts.length == 5) {
            return ("pdf".equals(parts[3]) && "page".equals(parts[4]))
                    || ("source".equals(parts[3]) && "raw".equals(parts[4]));
        }
        return parts.length >= 6 && "pdf".equals(parts[3]) && "page".equals(parts[4]);
    }
    private static String requestPath(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String context = request.getContextPath();
        if (context != null && !context.isEmpty() && uri.startsWith(context)) {
            return uri.substring(context.length());
        }
        return uri;
    }
}
