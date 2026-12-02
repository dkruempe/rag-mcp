package io.github.dkruempe.kb.admin;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

/** Security-relevant audit trail for web-triggered admin actions. */
@Component
public class AdminAudit {

    private static final Logger AUDIT = LoggerFactory.getLogger("kb.admin.audit");

    /** Values of credential-like fields are redacted before they reach the log. */
    private static final Pattern SECRET_VALUE = Pattern.compile(
            "(?i)\\b(password|passwd|secret|token|authorization|cookie)\\b\\s*[=:]\\s*"
                    + "(?:bearer\\s+)?\\S+");

    public void record(String user, String action, String target, String result) {
        AUDIT.info("action={} result={} user=\"{}\" target=\"{}\"",
                clean(action, 80), clean(result, 40), clean(user, 200), clean(target, 300));
    }

    private static String clean(String value, int max) {
        if (value == null || value.isBlank()) {
            return "-";
        }
        String cleaned = value.replaceAll("[\\p{Cntrl}\\p{Zl}\\p{Zp}]", "_");
        cleaned = SECRET_VALUE.matcher(cleaned).replaceAll("$1=[REDACTED]");
        if (cleaned.length() > max) {
            cleaned = cleaned.substring(0, max);
        }
        // Keep one event on one line and make forged key="value" pairs visible
        // as literal text instead of letting a quote break out of the field.
        return cleaned.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
