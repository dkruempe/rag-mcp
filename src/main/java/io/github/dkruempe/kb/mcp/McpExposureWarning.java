package io.github.dkruempe.kb.mcp;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Locale;

import io.github.dkruempe.kb.config.KbProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.stereotype.Component;

/**
 * Warns when the HTTP MCP endpoint is reachable from outside the machine and
 * no bearer token protects it. With an empty {@code KB_MCP_TOKEN} anyone who
 * can reach the port may search and trigger ingestion.
 *
 * <p>This is deliberately a warning, not a startup failure: loopback-only
 * deployments and reverse proxies with their own authentication stay usable.</p>
 */
@Component
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(name = "kb.mcp.transport", havingValue = "streamable-http",
        matchIfMissing = true)
public class McpExposureWarning implements ApplicationRunner {

    private static final Logger LOG = LoggerFactory.getLogger(McpExposureWarning.class);

    private final KbProperties properties;

    public McpExposureWarning(KbProperties properties) {
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        warnIfExposed();
    }

    /** Emits the warning and returns true when the unsafe combination is active. */
    boolean warnIfExposed() {
        KbProperties.Mcp mcp = properties == null ? null : properties.getMcp();
        if (mcp == null) {
            return false;
        }
        String token = mcp.getToken();
        String host = mcp.getHost();
        boolean tokenMissing = token == null || token.isBlank();
        if (!tokenMissing || isLoopback(host)) {
            return false;
        }
        LOG.warn("MCP HTTP endpoint is bound to non-loopback host '{}' port {} while "
                        + "KB_MCP_TOKEN is empty. Anyone who can reach this port can search "
                        + "and ingest documents. Set KB_MCP_TOKEN or bind kb.mcp.host to "
                        + "127.0.0.1.", clean(host), mcp.getPort());
        return true;
    }

    /**
     * Loopback without DNS: hostnames other than {@code localhost} are treated
     * as externally reachable, which is the safe direction for a warning.
     */
    static boolean isLoopback(String host) {
        if (host == null || host.isBlank()) {
            return false;
        }
        String candidate = host.strip();
        if (candidate.startsWith("[") && candidate.endsWith("]")) {
            candidate = candidate.substring(1, candidate.length() - 1);
        }
        String normalized = candidate.toLowerCase(Locale.ROOT);
        if ("localhost".equals(normalized)) {
            return true;
        }
        if (!normalized.matches("[0-9a-f:.]+")) {
            return false;
        }
        try {
            return InetAddress.getByName(normalized).isLoopbackAddress();
        } catch (UnknownHostException e) {
            return false;
        }
    }

    private static String clean(String value) {
        return value == null ? "" : value.replaceAll("[\\p{Cntrl}]", "_");
    }
}
