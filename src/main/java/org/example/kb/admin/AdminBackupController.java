package org.example.kb.admin;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseBody;

import java.io.IOException;
import java.util.Map;

@Controller
@ConditionalOnProperty(name = "kb.admin.enabled", havingValue = "true")
public class AdminBackupController {

    private final AdminBackupService backups;
    private final AdminJobService jobs;

    public AdminBackupController(AdminBackupService backups, AdminJobService jobs) {
        this.backups = backups;
        this.jobs = jobs;
    }

    @GetMapping(value = "/admin/backups", produces = "text/html;charset=UTF-8")
    @ResponseBody
    public String list(Authentication authentication, CsrfToken csrfToken) throws IOException {
        return AdminBackupPageRenderer.render(backups.list(), user(authentication),
                csrfToken.getToken(), null);
    }

    @PostMapping("/admin/backups")
    public String create(Authentication authentication) {
        AdminJob job = jobs.start(AdminJobType.BACKUP, Map.of(), user(authentication));
        return "redirect:/admin/jobs/" + job.id();
    }

    @PostMapping("/admin/backups/{name}/verify")
    public String verify(@PathVariable String name, Authentication authentication,
            CsrfToken csrfToken) throws IOException {
        String message = backups.verify(name);
        return AdminBackupPageRenderer.render(backups.list(), user(authentication),
                csrfToken.getToken(), message);
    }

    private static String user(Authentication authentication) {
        return authentication == null || authentication.getName() == null
                ? "admin" : authentication.getName();
    }
}
