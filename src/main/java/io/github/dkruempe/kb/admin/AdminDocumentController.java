package io.github.dkruempe.kb.admin;

import io.github.dkruempe.kb.domain.DocumentStatus;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@ConditionalOnProperty(name = "kb.admin.enabled", havingValue = "true")
public class AdminDocumentController {

    private final AdminDocumentService documents;

    public AdminDocumentController(AdminDocumentService documents) {
        this.documents = documents;
    }

    @GetMapping(value = "/admin/documents", produces = "text/html;charset=UTF-8")
    @ResponseBody
    public String list(@RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "") String status,
            Authentication authentication, CsrfToken csrfToken,
            @ModelAttribute("adminMessage") String message,
            @ModelAttribute("adminError") String error) {
        DocumentStatus filter = AdminDocumentService.parseStatus(status);
        return AdminDocumentPageRenderer.list(documents.list(q, filter),
                documents.sourceNames(), q, filter, user(authentication),
                csrfToken.getToken(), message, error);
    }

    @PostMapping("/admin/documents/{id}/enable")
    public String enable(@PathVariable long id, Authentication authentication,
            RedirectAttributes redirect) {
        return setEnabled(id, true, authentication, redirect);
    }

    @PostMapping("/admin/documents/{id}/disable")
    public String disable(@PathVariable long id, Authentication authentication,
            RedirectAttributes redirect) {
        return setEnabled(id, false, authentication, redirect);
    }

    private String setEnabled(long id, boolean enabled, Authentication authentication,
            RedirectAttributes redirect) {
        try {
            AdminJob job = documents.setEnabled(id, enabled, user(authentication));
            return "redirect:/admin/jobs/" + job.id();
        } catch (RuntimeException e) {
            redirect.addFlashAttribute("adminError", e.getMessage());
            return "redirect:/admin/documents";
        }
    }

    private static String user(Authentication authentication) {
        return authentication == null || authentication.getName() == null
                ? "admin" : authentication.getName();
    }
}
