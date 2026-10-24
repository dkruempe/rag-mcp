package org.example.kb.mcp;

import java.time.Duration;

import org.example.kb.config.KbProperties;
import org.example.kb.config.KbRuntime;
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
                .serverInfo("kb", "0.1.0")
                .instructions("""
                        Local knowledge base. Cite every claim as [doc_id:Lx-Ly].
                        Use kb_search first, then kb_get_document to verify.
                        """)
                .requestTimeout(Duration.ofSeconds(properties.getMcp().getRequestTimeoutSeconds()))
                .tools(tools.toolSpecifications())
                .build();
    }
}
