package io.github.dkruempe.kb.mcp;

import java.time.Duration;
import java.util.Objects;

import io.github.dkruempe.kb.config.BuildInfo;
import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.config.KbRuntime;
import org.springframework.boot.autoconfigure.condition.ConditionalOnNotWebApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.server.transport.StdioServerTransportProvider;

@Configuration
@ConditionalOnNotWebApplication
@ConditionalOnProperty(name = "kb.mcp.transport", havingValue = "stdio")
public class McpStdioConfiguration {

    @Bean(destroyMethod = "close")
    public McpSyncServer mcpServer(KbToolCatalog tools, KbProperties properties) {
        StdioServerTransportProvider transport = new StdioServerTransportProvider(
                McpJsonDefaults.getMapper(), System.in, KbRuntime.stdioOut());
        return McpServer.sync(transport)
                .serverInfo("kb", Objects.requireNonNullElse(BuildInfo.version(), "dev"))
                .instructions(KbToolCatalog.instructions())
                .requestTimeout(Duration.ofSeconds(properties.getMcp().getRequestTimeoutSeconds()))
                .tools(tools.toolSpecifications())
                .build();
    }
}
