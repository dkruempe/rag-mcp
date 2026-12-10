package io.github.dkruempe.kb.web;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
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

    public FrontendRouteFilter() {
        this(new ClassPathResource("static/ui/index.html"));
    }

    FrontendRouteFilter(Resource appIndex) {
        this.appIndex = appIndex;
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
        if ("GET".equals(request.getMethod()) && isUiRoute(path)) {
            request.getRequestDispatcher(APP_INDEX).forward(request, response);
            return;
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
                || path.equals("/documents") || path.equals("/status")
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

    private static String requestPath(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String context = request.getContextPath();
        if (context != null && !context.isEmpty() && uri.startsWith(context)) {
            return uri.substring(context.length());
        }
        return uri;
    }
}
