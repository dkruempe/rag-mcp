package io.github.dkruempe.kb.admin;

import java.io.IOException;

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
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@ConditionalOnProperty(name = "kb.admin.enabled", havingValue = "true")
public class AdminImportController {

    private final AdminImportService imports;

    public AdminImportController(AdminImportService imports) {
        this.imports = imports;
    }

    @GetMapping(value = "/admin/import", produces = "text/html;charset=UTF-8")
    @ResponseBody
    public String list(Authentication authentication, CsrfToken csrfToken,
            @ModelAttribute("adminMessage") String message,
            @ModelAttribute("adminError") String error) throws IOException {
        return AdminImportPageRenderer.render(imports.list(), imports.lastResult(),
                imports.pendingId(), imports.maxBytes(), imports.targetDatabaseLabel(),
                imports.targetSupportsDerbyImport(), user(authentication),
                csrfToken.getToken(), message, error);
    }

    @PostMapping("/admin/import")
    public String upload(@RequestParam("file") MultipartFile file, Authentication authentication,
            RedirectAttributes redirect) {
        try {
            AdminImportService.Bundle bundle = imports.store(file, user(authentication));
            redirect.addFlashAttribute("adminMessage", "Uploaded " + bundle.originalName()
                    + " (" + bundle.id() + "). Review the manifest, then apply on next restart.");
        } catch (IOException | RuntimeException e) {
            redirect.addFlashAttribute("adminError", message(e));
        }
        return "redirect:/admin/import";
    }

    @PostMapping("/admin/import/{id}/pending")
    public String pending(@PathVariable String id, Authentication authentication,
            RedirectAttributes redirect) {
        try {
            imports.markPending(id, user(authentication));
            redirect.addFlashAttribute("adminMessage",
                    "Import marked pending. Restart the container to apply it.");
        } catch (IOException | RuntimeException e) {
            redirect.addFlashAttribute("adminError", message(e));
        }
        return "redirect:/admin/import";
    }

    @PostMapping("/admin/import/{id}/delete")
    public String delete(@PathVariable String id, Authentication authentication,
            RedirectAttributes redirect) {
        try {
            imports.delete(id, user(authentication));
            redirect.addFlashAttribute("adminMessage", "Import deleted.");
        } catch (IOException | RuntimeException e) {
            redirect.addFlashAttribute("adminError", message(e));
        }
        return "redirect:/admin/import";
    }

    private static String user(Authentication authentication) {
        return authentication == null || authentication.getName() == null
                ? "admin" : authentication.getName();
    }

    private static String message(Exception e) {
        String message = e.getMessage();
        return message == null || message.isBlank() ? e.getClass().getSimpleName() : message;
    }
}
