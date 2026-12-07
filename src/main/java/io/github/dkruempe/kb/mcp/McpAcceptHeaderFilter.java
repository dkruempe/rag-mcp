package io.github.dkruempe.kb.mcp;

import java.io.IOException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.Locale;

import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Tolerates clients that send {@code Accept: application/json} without the
 * {@code text/event-stream} media type that the Streamable HTTP transport
 * requires. The MCP specification asks clients for both; some directory
 * scanners and simple JSON clients send only application/json and then receive
 * a 400 for {@code tools/list}. Appending the SSE type is harmless for normal
 * requests and keeps SSE responses working.
 */
public class McpAcceptHeaderFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        String accept = request.getHeader("Accept");
        if (accept == null || accept.isBlank()) {
            accept = "application/json, text/event-stream";
        } else if (!accept.toLowerCase(Locale.ROOT).contains("text/event-stream")) {
            accept = accept + ", text/event-stream";
        }
        String effective = accept;
        HttpServletRequestWrapper wrapper = new HttpServletRequestWrapper(request) {
            @Override
            public String getHeader(String name) {
                return "Accept".equalsIgnoreCase(name) ? effective : super.getHeader(name);
            }

            @Override
            public Enumeration<String> getHeaders(String name) {
                return "Accept".equalsIgnoreCase(name)
                        ? Collections.enumeration(java.util.List.of(effective))
                        : super.getHeaders(name);
            }
        };
        filterChain.doFilter(wrapper, response);
    }
}
