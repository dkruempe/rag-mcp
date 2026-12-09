package io.github.dkruempe.kb.admin;

import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.ingest.SourceConfig;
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
            @ModelAttribute("adminMessage") String message,
            @ModelAttribute("adminError") String error) {
        return AdminSourcePageRenderer.list(sources.all(), user(authentication),
                csrfToken.getToken(), message, error);
    }

    @GetMapping(value = "/admin/sources/new", produces = "text/html;charset=UTF-8")
    @ResponseBody
    public String createForm(Authentication authentication, CsrfToken csrfToken,
            @ModelAttribute("adminError") String error) {
        return AdminSourcePageRenderer.form(null, SourceConfig.defaults(),
                user(authentication), csrfToken.getToken(), null, error);
    }

    @GetMapping(value = "/admin/sources/{id}", produces = "text/html;charset=UTF-8")
    @ResponseBody
    public String editForm(@PathVariable long id, Authentication authentication,
            CsrfToken csrfToken, @ModelAttribute("adminError") String error,
            @ModelAttribute("adminMessage") String message) {
        SourceRecord source = sources.find(id);
        if (source == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown source");
        }
        return AdminSourcePageRenderer.form(source, sources.config(source),
                user(authentication), csrfToken.getToken(), message, error);
    }

    @PostMapping("/admin/sources")
    public String save(@RequestParam Map<String, String> form, Authentication authentication,
            RedirectAttributes redirect) {
        Long id = parseId(form.get("id"));
        String user = user(authentication);
        AdminSourceService.Form values = new AdminSourceService.Form(
                form.get("kind"),
                form.get("name"),
                form.get("baseUri"),
                form.get("licenseTag"),
                form.get("product"),
                form.get("version"),
                form.get("lang"),
                Boolean.parseBoolean(form.get("recursive")),
                form.get("configJson"),
                Boolean.parseBoolean(form.get("enabled")));
        try {
            SourceRecord saved = sources.save(id, values);
            audit.record(user, "source.save", form.get("name"), "SAVED");
            redirect.addFlashAttribute("adminMessage",
                    "Source saved. Next: run a bounded preflight, then start the ingest.");
            Long target = saved == null ? id : saved.id();
            return target == null || target <= 0
                    ? "redirect:/admin/sources"
                    : "redirect:/admin/sources/" + target;
        } catch (RuntimeException e) {
            audit.record(user, "source.save", form.get("name"), "FAILED");
            redirect.addFlashAttribute("adminError", e.getMessage());
            String target;
            if (id == null) {
                target = "/admin/sources/new";
            } else if (sources.find(id) != null) {
                target = "/admin/sources/" + id;
            } else {
                target = "/admin/sources";
            }
            return "redirect:" + target;
        }
    }

    @PostMapping("/admin/sources/{id}/enable")
    public String enable(@PathVariable long id, Authentication authentication,
            RedirectAttributes redirect) {
        return setEnabled(id, true, authentication, redirect);
    }

    @PostMapping("/admin/sources/{id}/disable")
    public String disable(@PathVariable long id, Authentication authentication,
            RedirectAttributes redirect) {
        return setEnabled(id, false, authentication, redirect);
    }

    @PostMapping("/admin/sources/{id}/test")
    public String test(@PathVariable long id,
            @RequestParam(defaultValue = "5") int limit,
            @RequestParam(defaultValue = "2") int previewChunks,
            Authentication authentication) {
        AdminJob job = sources.test(id, limit, previewChunks, user(authentication));
        return "redirect:/admin/jobs/" + job.id();
    }

    @PostMapping("/admin/sources/{id}/ingest")
    public String ingest(@PathVariable long id, @RequestParam(defaultValue = "false") boolean fullRescan,
            Authentication authentication) {
        AdminJob job = sources.ingest(id, fullRescan, user(authentication));
        return "redirect:/admin/jobs/" + job.id();
    }

    private String setEnabled(long id, boolean enabled, Authentication authentication,
            RedirectAttributes redirect) {
        String user = user(authentication);
        try {
            SourceRecord source = sources.setEnabled(id, enabled);
            audit.record(user, enabled ? "source.enable" : "source.disable",
                    source.name(), "SAVED");
            redirect.addFlashAttribute("adminMessage",
                    "Source " + (enabled ? "enabled" : "disabled") + ".");
        } catch (RuntimeException e) {
            audit.record(user, enabled ? "source.enable" : "source.disable",
                    Long.toString(id), "FAILED");
            redirect.addFlashAttribute("adminError", e.getMessage());
        }
        return "redirect:/admin/sources";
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
