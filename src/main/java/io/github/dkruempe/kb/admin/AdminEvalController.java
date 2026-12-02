package io.github.dkruempe.kb.admin;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;

@Controller
@ConditionalOnProperty(name = "kb.admin.enabled", havingValue = "true")
public class AdminEvalController {

    private final AdminEvalService evals;

    public AdminEvalController(AdminEvalService evals) {
        this.evals = evals;
    }

    @GetMapping(value = "/admin/evals", produces = "text/html;charset=UTF-8")
    @ResponseBody
    public String list(Authentication authentication, CsrfToken csrfToken) throws IOException {
        return AdminEvalPageRenderer.render(evals.files(), evals.runs(),
                user(authentication), csrfToken.getToken());
    }

    @PostMapping("/admin/evals")
    public String start(@RequestParam String file,
            @RequestParam(defaultValue = "hybrid") String mode,
            @RequestParam(defaultValue = "10") int topK,
            @RequestParam(defaultValue = "false") boolean diagnostics,
            Authentication authentication) {
        AdminJob job = evals.start(file, mode, topK, diagnostics, user(authentication));
        return "redirect:/admin/jobs/" + job.id();
    }

    @GetMapping(value = "/admin/evals/{name}/report", produces = "text/plain;charset=UTF-8")
    @ResponseBody
    public String report(@PathVariable String name) throws IOException {
        try {
            return evals.report(name);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage());
        }
    }

    private static String user(Authentication authentication) {
        return authentication == null || authentication.getName() == null
                ? "admin" : authentication.getName();
    }
}
