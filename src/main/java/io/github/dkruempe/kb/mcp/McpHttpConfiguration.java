package io.github.dkruempe.kb.mcp;

import java.time.Duration;
import java.util.Map;
import java.util.Objects;

import io.github.dkruempe.kb.config.BuildInfo;
import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.ops.KbMetrics;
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
        // The SDK treats a null duration as "disabled"; passing null explicitly is
        // required because the builder defaults to 30-minute schedulers.
        return HttpServletStreamableServerTransportProvider.builder()
                .mcpEndpoint(properties.getMcp().getPath())
                .contextExtractor(request -> McpTransportContext.create(Map.of(
                        AdminIngestService.TRANSPORT_REMOTE_ADDRESS,
                        String.valueOf(request.getRemoteAddr()))))
                .keepAliveInterval(properties.getMcp().keepAliveInterval())
                .sessionSweepInterval(properties.getMcp().sessionSweepInterval())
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
    public FilterRegistrationBean<McpRequestTimingFilter> mcpRequestTimingFilter(
            KbProperties properties, KbMetrics metrics) {
        FilterRegistrationBean<McpRequestTimingFilter> registration =
                new FilterRegistrationBean<>(new McpRequestTimingFilter(metrics));
        registration.addUrlPatterns(properties.getMcp().getPath());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        registration.setAsyncSupported(true);
        return registration;
    }

    @Bean
    public FilterRegistrationBean<McpTokenFilter> mcpTokenFilter(KbProperties properties) {
        FilterRegistrationBean<McpTokenFilter> registration =
                new FilterRegistrationBean<>(new McpTokenFilter(properties.getMcp().getToken()));
        registration.addUrlPatterns(properties.getMcp().getPath());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 1);
        registration.setAsyncSupported(true);
        return registration;
    }

    /**
     * Adds a client-actionable hint to the SDK's 404 for an unknown/expired session. The
     * response status, content type and JSON-RPC body stay untouched.
     */
    @Bean
    public FilterRegistrationBean<McpSessionHintFilter> mcpSessionHintFilter(KbProperties properties) {
        FilterRegistrationBean<McpSessionHintFilter> registration =
                new FilterRegistrationBean<>(new McpSessionHintFilter());
        registration.addUrlPatterns(properties.getMcp().getPath());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 2);
        registration.setAsyncSupported(true);
        return registration;
    }

    @Bean(destroyMethod = "close")
    public McpSyncServer mcpServer(HttpServletStreamableServerTransportProvider provider,
            KbToolCatalog tools, KbProperties properties) {
        return McpServer.sync(provider)
                .serverInfo("kb", Objects.requireNonNullElse(BuildInfo.version(), "dev"))
                .instructions(KbToolCatalog.instructions())
                .requestTimeout(Duration.ofSeconds(properties.getMcp().getRequestTimeoutSeconds()))
                .tools(tools.toolSpecifications())
                .build();
    }
}
