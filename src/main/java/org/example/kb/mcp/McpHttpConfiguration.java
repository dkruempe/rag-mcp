package org.example.kb.mcp;

import java.time.Duration;
import java.util.Map;

import org.example.kb.config.KbProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.server.transport.HttpServletStreamableServerTransportProvider;
import jakarta.servlet.http.HttpServlet;

@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(name = "kb.mcp.transport", havingValue = "streamable-http", matchIfMissing = true)
public class McpHttpConfiguration {

    @Bean
    public HttpServletStreamableServerTransportProvider mcpTransportProvider(KbProperties properties) {
        return HttpServletStreamableServerTransportProvider.builder()
                .mcpEndpoint(properties.getMcp().getPath())
                .contextExtractor(request -> McpTransportContext.create(Map.of(
                        AdminIngestService.TRANSPORT_REMOTE_ADDRESS,
                        String.valueOf(request.getRemoteAddr()))))
                .build();
    }

    @Bean
    public ServletRegistrationBean<HttpServlet> mcpServlet(
            HttpServletStreamableServerTransportProvider provider, KbProperties properties) {
        ServletRegistrationBean<HttpServlet> registration = new ServletRegistrationBean<>(
                provider, properties.getMcp().getPath());
        registration.setName("kb-mcp");
        registration.setAsyncSupported(true);
        registration.setLoadOnStartup(1);
        return registration;
    }

    @Bean
    public FilterRegistrationBean<McpTokenFilter> mcpTokenFilter(KbProperties properties) {
        FilterRegistrationBean<McpTokenFilter> registration =
                new FilterRegistrationBean<>(new McpTokenFilter(properties.getMcp().getToken()));
        registration.addUrlPatterns(properties.getMcp().getPath());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    @Bean(destroyMethod = "close")
    public McpSyncServer mcpServer(HttpServletStreamableServerTransportProvider provider,
            KbToolCatalog tools, KbProperties properties) {
        return McpServer.sync(provider)
                .serverInfo("kb", "0.1.0")
                .instructions(instructions())
                .requestTimeout(Duration.ofSeconds(properties.getMcp().getRequestTimeoutSeconds()))
                .tools(tools.toolSpecifications())
                .build();
    }

    private static String instructions() {
        return """
                Local knowledge base for technical documentation and internal handbooks.
                Call kb_search before answering a technical question. If total_matches exceeds
                returned, page with offset=next_offset instead of rewording the query.
                Verify and expand the best hit with kb_get_document using chunk_id (or the
                citation lines); honor its truncated / next_section_ordinal fields instead of
                assuming you saw the whole document. Base every answer on the returned evidence
                and cite it as [doc_id:Lx-Ly]. Do not invent identifiers, commands or
                configuration keys.
                """;
    }
}
