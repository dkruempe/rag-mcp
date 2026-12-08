package io.github.dkruempe.kb.mcp;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.config.NetAddresses;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.stereotype.Component;

/**
 * Refuses to expose an unauthenticated MCP endpoint on a non-loopback address.
 *
 * <p>An empty {@code KB_MCP_TOKEN} on {@code 0.0.0.0} or a LAN address means anyone
 * who can reach the port may search and read the knowledge base. That combination is
 * almost always a mistake, so the application stops at startup instead of logging a
 * warning that operators tend to miss. Loopback-only deployments stay usable without a
 * token, and an operator who really wants an open endpoint behind their own reverse
 * proxy can set {@code kb.mcp.allow-unauthenticated=true} explicitly.</p>
 *
 * <p>The token value is never logged. Comparisons happen in
 * {@link McpTokenFilter} with {@link java.security.MessageDigest#isEqual}.</p>
 */
@Component
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(name = "kb.mcp.transport", havingValue = "streamable-http",
        matchIfMissing = true)
public class McpExposureGuard implements ApplicationRunner {

    private static final Logger LOG = LoggerFactory.getLogger(McpExposureGuard.class);

    private final KbProperties properties;

    public McpExposureGuard(KbProperties properties) {
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        enforce();
    }

    /**
     * Validates the exposure and returns {@code true} when the unsafe combination was
     * found. Package-private for tests.
     *
     * @throws IllegalStateException when an unauthenticated endpoint is bound to a
     *         non-loopback host and the explicit override is off
     */
    boolean enforce() {
        KbProperties.Mcp mcp = properties == null ? null : properties.getMcp();
        if (mcp == null) {
            return false;
        }
        boolean exposed = validate(mcp.getHost(), mcp.getPort(), mcp.getToken(),
                mcp.isAllowUnauthenticated(), oauthConfigured(mcp));
        if (exposed) {
            LOG.warn("MCP HTTP endpoint is bound to non-loopback host '{}' port {} without a "
                            + "bearer token because kb.mcp.allow-unauthenticated=true. Anyone who "
                            + "can reach this port can search and ingest documents.",
                    clean(mcp.getHost()), mcp.getPort());
        }
        return exposed;
    }

    /**
     * Validates a fully bound environment before the web server starts. This is
     * the primary enforcement point; {@link #enforce()} repeats the check after
     * the context is ready for defensiveness and tests.
     */
    public static void validate(org.springframework.core.env.Environment environment) {
        String transport = environment.getProperty("kb.mcp.transport", "streamable-http");
        if (!"streamable-http".equalsIgnoreCase(transport)) {
            return;
        }
        // server.address/port are what the servlet container actually binds. They
        // default to kb.mcp.host/port in application.yml but can be overridden
        // independently (SERVER_ADDRESS), so validate the effective value.
        String host = environment.getProperty("server.address",
                environment.getProperty("kb.mcp.host", "127.0.0.1"));
        Integer port = environment.getProperty("server.port", Integer.class,
                environment.getProperty("kb.mcp.port", Integer.class, 8080));
        String token = environment.getProperty("kb.mcp.token", "");
        boolean allow = Boolean.TRUE.equals(environment.getProperty(
                "kb.mcp.allow-unauthenticated", Boolean.class, false));
        boolean oauth = Boolean.TRUE.equals(environment.getProperty(
                "kb.mcp.oauth.enabled", Boolean.class, false))
                && !environment.getProperty("kb.mcp.oauth.password", "").isBlank();
        validate(host, port == null ? 8080 : port, token, allow, oauth);
    }

    private static boolean oauthConfigured(KbProperties.Mcp mcp) {
        return mcp.getOauth() != null && mcp.getOauth().isEnabled()
                && mcp.getOauth().getPassword() != null
                && !mcp.getOauth().getPassword().isBlank();
    }

    /**
     * @return true when the unsafe combination is explicitly allowed (and therefore
     *         only warned about)
     * @throws IllegalStateException when an unauthenticated endpoint is bound to a
     *         non-loopback host without the explicit opt-out
     */
    public static boolean validate(String host, int port, String token, boolean allow) {
        return validate(host, port, token, allow, false);
    }

    /**
     * OAuth-enabled servers authenticate every MCP call through the resource
     * server even when no static token is configured, so they are not treated as
     * unauthenticated.
     */
    public static boolean validate(String host, int port, String token, boolean allow,
            boolean oauthEnabled) {
        boolean tokenMissing = token == null || token.isBlank();
        if (oauthEnabled || !tokenMissing || isLoopback(host)) {
            return false;
        }
        if (allow) {
            return true;
        }
        throw new IllegalStateException(
                "Refusing to start: the MCP HTTP endpoint is bound to non-loopback host '"
                        + clean(host) + "' port " + port
                        + " while KB_MCP_TOKEN is empty. Set KB_MCP_TOKEN (recommended), bind "
                        + "kb.mcp.host to 127.0.0.1, or set kb.mcp.allow-unauthenticated=true "
                        + "only when a trusted reverse proxy authenticates every caller.");
    }

    /** Delegates to the shared address predicate. */
    public static boolean isLoopback(String host) {
        return NetAddresses.isLoopback(host);
    }

    private static String clean(String value) {
        return value == null ? "" : value.replaceAll("[\\p{Cntrl}]", "_");
    }
}
