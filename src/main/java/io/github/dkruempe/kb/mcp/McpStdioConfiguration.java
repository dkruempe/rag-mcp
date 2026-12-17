package io.github.dkruempe.kb.mcp;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.dkruempe.kb.config.BuildInfo;
import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.config.KbRuntime;
import io.github.dkruempe.kb.config.ModeRunner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

    private static final Logger log = LoggerFactory.getLogger(McpStdioConfiguration.class);

    @Bean(destroyMethod = "close")
    public McpSyncServer mcpServer(KbToolCatalog tools, KbProperties properties,
            ModeRunner modeRunner) {
        InputStream input = watchForEof(System.in, modeRunner::releaseStdio);
        StdioServerTransportProvider transport = new StdioServerTransportProvider(
                McpJsonDefaults.getMapper(), input, KbRuntime.stdioOut());
        return McpServer.sync(transport)
                .serverInfo("kb", Objects.requireNonNullElse(BuildInfo.version(), "dev"))
                .instructions(KbToolCatalog.instructions())
                .requestTimeout(Duration.ofSeconds(properties.getMcp().getRequestTimeoutSeconds()))
                .tools(tools.toolSpecifications())
                .build();
    }

    /**
     * Wraps an input stream so the first EOF or read failure releases the stdio
     * process lifecycle latch. The MCP stdio transport blocks on this stream;
     * without the callback a closed client stdin left the JVM and the instance
     * lock alive forever.
     */
    static InputStream watchForEof(InputStream delegate, Runnable onEof) {
        return new EofWatchingInputStream(delegate, onEof);
    }

    private static final class EofWatchingInputStream extends FilterInputStream {

        private final Runnable onEof;
        private final AtomicBoolean fired = new AtomicBoolean();

        private EofWatchingInputStream(InputStream delegate, Runnable onEof) {
            super(delegate);
            this.onEof = onEof;
        }

        @Override
        public int read() throws IOException {
            try {
                int value = super.read();
                if (value < 0) {
                    signalEof();
                }
                return value;
            } catch (IOException e) {
                signalEof();
                throw e;
            }
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            try {
                int read = super.read(buffer, offset, length);
                if (read < 0) {
                    signalEof();
                }
                return read;
            } catch (IOException e) {
                signalEof();
                throw e;
            }
        }

        @Override
        public void close() throws IOException {
            signalEof();
            super.close();
        }

        private void signalEof() {
            if (fired.compareAndSet(false, true)) {
                try {
                    onEof.run();
                } catch (RuntimeException e) {
                    log.warn("Cannot handle MCP stdio EOF: {}", e.getMessage());
                }
            }
        }
    }
}
