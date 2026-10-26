package org.example.kb.admin;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Security-relevant audit trail for web-triggered admin actions. */
@Component
public class AdminAudit {

    private static final Logger AUDIT = LoggerFactory.getLogger("kb.admin.audit");

    public void record(String user, String action, String target, String result) {
        AUDIT.info("action={} result={} user=\"{}\" target=\"{}\"",
                clean(action, 80), clean(result, 40), clean(user, 200), clean(target, 300));
    }

    private static String clean(String value, int max) {
        if (value == null || value.isBlank()) {
            return "-";
        }
        String cleaned = value.replaceAll("\\p{Cntrl}", "_");
        return cleaned.length() <= max ? cleaned : cleaned.substring(0, max);
    }
}
