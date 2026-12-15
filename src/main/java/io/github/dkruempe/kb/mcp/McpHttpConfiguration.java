package io.github.dkruempe.kb.mcp;

import java.time.Duration;
import java.util.Map;
import java.util.Objects;

import io.github.dkruempe.kb.config.BuildInfo;
import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.mcp.oauth.OAuthStore;
import io.github.dkruempe.kb.ops.KbMetrics;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpStatelessSyncServer;
import io.modelcontextprotocol.server.transport.HttpServletStatelessServerTransport;
import jakarta.servlet.http.HttpServlet;

@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(name = "kb.mcp.transport", havingValue = "streamable-http", matchIfMissing = true)
public class McpHttpConfiguration {

    @Bean
    public HttpServletStatelessServerTransport mcpTransportProvider(KbProperties properties) {
        // Stateless Streamable HTTP: every POST is independent, so directory
        // scanners and simple clients do not need to retain Mcp-Session-Id.
        return HttpServletStatelessServerTransport.builder()
                .messageEndpoint(properties.getMcp().getPath())
                .contextExtractor(request -> McpTransportContext.create(Map.of(
                        AdminIngestService.TRANSPORT_REMOTE_ADDRESS,
                        String.valueOf(request.getRemoteAddr()))))
                .build();
    }

    @Bean
    public ServletRegistrationBean<HttpServlet> mcpServlet(
            HttpServletStatelessServerTransport provider, KbProperties properties) {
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
    public FilterRegistrationBean<McpTokenFilter> mcpTokenFilter(KbProperties properties,
            ObjectProvider<OAuthStore> oauthStore) {
        boolean oauthEnabled = properties.getMcp().getOauth().isEnabled();
        FilterRegistrationBean<McpTokenFilter> registration = new FilterRegistrationBean<>(
                new McpTokenFilter(properties.getMcp().getToken(),
                        oauthStore.getIfAvailable(), oauthEnabled));
        registration.addUrlPatterns(properties.getMcp().getPath());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 1);
        registration.setAsyncSupported(true);
        return registration;
    }

    @Bean
    public FilterRegistrationBean<McpConcurrencyFilter> mcpConcurrencyFilter(
            KbProperties properties) {
        FilterRegistrationBean<McpConcurrencyFilter> registration =
                new FilterRegistrationBean<>(new McpConcurrencyFilter(properties));
        registration.addUrlPatterns(properties.getMcp().getPath());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 2);
        registration.setAsyncSupported(true);
        return registration;
    }

    /**
     * Appends text/event-stream to an Accept header that only lists
     * application/json. Directory scanners commonly send the narrow header.
     */
    @Bean
    public FilterRegistrationBean<McpAcceptHeaderFilter> mcpAcceptHeaderFilter(
            KbProperties properties) {
        FilterRegistrationBean<McpAcceptHeaderFilter> registration =
                new FilterRegistrationBean<>(new McpAcceptHeaderFilter());
        registration.addUrlPatterns(properties.getMcp().getPath());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 3);
        registration.setAsyncSupported(true);
        return registration;
    }

    @Bean(destroyMethod = "close")
    public McpStatelessSyncServer mcpServer(HttpServletStatelessServerTransport provider,
            KbToolCatalog tools, KbProperties properties) {
        return McpServer.sync(provider)
                .serverInfo("kb", Objects.requireNonNullElse(BuildInfo.version(), "dev"))
                .instructions(KbToolCatalog.instructions())
                .requestTimeout(Duration.ofSeconds(properties.getMcp().getRequestTimeoutSeconds()))
                .tools(tools.statelessToolSpecifications())
                .build();
    }
}
