package org.example.kb.admin;

import org.example.kb.domain.SourceRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.Map;

@Controller
@ConditionalOnProperty(name = "kb.admin.enabled", havingValue = "true")
public class AdminSourceController {

    private final AdminSourceService sources;
    private final AdminAudit audit;

    public AdminSourceController(AdminSourceService sources, AdminAudit audit) {
        this.sources = sources;
        this.audit = audit;
    }

    @GetMapping(value = "/admin/sources", produces = "text/html;charset=UTF-8")
    @ResponseBody
    public String list(Authentication authentication, CsrfToken csrfToken,
            @ModelAttribute("adminMessage") String message) {
        return AdminSourcePageRenderer.list(sources.all(), user(authentication),
                csrfToken.getToken(), message);
    }

    @GetMapping(value = "/admin/sources/new", produces = "text/html;charset=UTF-8")
    @ResponseBody
    public String createForm(Authentication authentication, CsrfToken csrfToken,
            @ModelAttribute("adminError") String error) {
        return AdminSourcePageRenderer.form(null, user(authentication), csrfToken.getToken(),
                error);
    }

    @GetMapping(value = "/admin/sources/{id}", produces = "text/html;charset=UTF-8")
    @ResponseBody
    public String editForm(@PathVariable long id, Authentication authentication,
            CsrfToken csrfToken, @ModelAttribute("adminError") String error) {
        SourceRecord source = sources.all().stream()
                .filter(item -> item.id() == id).findFirst().orElse(null);
        if (source == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown source");
        }
        return AdminSourcePageRenderer.form(source, user(authentication), csrfToken.getToken(),
                error);
    }

    @PostMapping("/admin/sources")
    public String save(@RequestParam Map<String, String> form, Authentication authentication,
            RedirectAttributes redirect) {
        Long id = parseId(form.get("id"));
        String user = user(authentication);
        try {
            sources.save(id, form.get("kind"), form.get("name"), form.get("baseUri"),
                    form.get("licenseTag"), form.get("configJson"),
                    Boolean.parseBoolean(form.get("enabled")));
            audit.record(user, "source.save", form.get("name"), "SAVED");
            redirect.addFlashAttribute("adminMessage", "Source saved.");
            return "redirect:/admin/sources";
        } catch (RuntimeException e) {
            audit.record(user, "source.save", form.get("name"), "FAILED");
            redirect.addFlashAttribute("adminError", e.getMessage());
            String target;
            if (id == null) {
                target = "/admin/sources/new";
            } else if (sources.all().stream().anyMatch(item -> item.id() == id)) {
                target = "/admin/sources/" + id;
            } else {
                target = "/admin/sources";
            }
            return "redirect:" + target;
        }
    }

    @PostMapping("/admin/sources/{id}/test")
    public String test(@PathVariable long id, Authentication authentication) {
        AdminJob job = sources.test(id, user(authentication));
        return "redirect:/admin/jobs/" + job.id();
    }

    @PostMapping("/admin/sources/{id}/ingest")
    public String ingest(@PathVariable long id, @RequestParam(defaultValue = "false") boolean fullRescan,
            Authentication authentication) {
        AdminJob job = sources.ingest(id, fullRescan, user(authentication));
        return "redirect:/admin/jobs/" + job.id();
    }

    private static Long parseId(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid source id");
        }
    }

    private static String user(Authentication authentication) {
        return authentication == null || authentication.getName() == null
                ? "admin" : authentication.getName();
    }
}
