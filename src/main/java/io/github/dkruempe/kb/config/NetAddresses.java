package io.github.dkruempe.kb.config;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Locale;

/** Network address predicates shared by startup guards and diagnostics. */
public final class NetAddresses {

    private NetAddresses() {
    }

    /**
     * Loopback without DNS: hostnames other than {@code localhost} are treated as
     * externally reachable, which is the safe direction for a security guard.
     */
    public static boolean isLoopback(String host) {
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
}
