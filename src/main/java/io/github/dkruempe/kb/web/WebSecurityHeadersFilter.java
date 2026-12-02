package io.github.dkruempe.kb.web;

import java.io.IOException;
import java.io.PrintWriter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Defense-in-depth headers for the server-rendered UI.
 *
 * <p>The app has no inline scripts or styles and loads every asset from
 * {@code /assets}, so the policy can stay strict. The same-origin PDF page
 * viewer embeds a same-origin iframe, which is why {@code frame-ancestors}
 * allows {@code 'self'} rather than denying framing entirely.</p>
 *
 * <p>The CSP is attached only to HTML responses. A controller that already
 * set a policy keeps it; the default never overwrites a more specific one.</p>
 */
@Component
public class WebSecurityHeadersFilter extends OncePerRequestFilter {

    static final String CONTENT_SECURITY_POLICY =
            "default-src 'self'; img-src 'self' data:; style-src 'self'; "
                    + "script-src 'self'; object-src 'none'; base-uri 'self'; "
                    + "frame-ancestors 'self'; form-action 'self'";

    static final String CSP_HEADER = "Content-Security-Policy";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        response.setHeader("Referrer-Policy", "same-origin");
        filterChain.doFilter(request, new CspResponseWrapper(response));
    }

    /**
     * Adds the CSP once the response is known to be HTML. Content type can be
     * set through several servlet APIs, so all of them are observed and the
     * header is written before the first body byte.
     */
    private static final class CspResponseWrapper extends HttpServletResponseWrapper {

        private boolean resolved;

        private CspResponseWrapper(HttpServletResponse response) {
            super(response);
        }

        @Override
        public void setContentType(String type) {
            super.setContentType(type);
            applyIfHtml();
        }

        @Override
        public void setHeader(String name, String value) {
            super.setHeader(name, value);
            if (CSP_HEADER.equalsIgnoreCase(name)) {
                resolved = true;
            } else if ("Content-Type".equalsIgnoreCase(name)) {
                applyIfHtml();
            }
        }

        @Override
        public void addHeader(String name, String value) {
            super.addHeader(name, value);
            if (CSP_HEADER.equalsIgnoreCase(name)) {
                resolved = true;
            } else if ("Content-Type".equalsIgnoreCase(name)) {
                applyIfHtml();
            }
        }

        @Override
        public PrintWriter getWriter() throws IOException {
            applyIfHtml();
            return super.getWriter();
        }

        @Override
        public ServletOutputStream getOutputStream() throws IOException {
            applyIfHtml();
            return super.getOutputStream();
        }

        @Override
        public void flushBuffer() throws IOException {
            applyIfHtml();
            super.flushBuffer();
        }

        @Override
        public void reset() {
            super.reset();
            // A reset clears headers, so allow a later content type to add the
            // policy again.
            resolved = false;
        }

        private void applyIfHtml() {
            if (resolved) {
                return;
            }
            String contentType = getContentType();
            if (contentType == null || !isHtml(contentType)) {
                return;
            }
            resolved = true;
            if (!containsHeader(CSP_HEADER)) {
                super.setHeader(CSP_HEADER, CONTENT_SECURITY_POLICY);
            }
        }

        private static boolean isHtml(String contentType) {
            String type = contentType.toLowerCase(java.util.Locale.ROOT);
            return type.startsWith("text/html") || type.startsWith("application/xhtml+xml");
        }
    }
}
