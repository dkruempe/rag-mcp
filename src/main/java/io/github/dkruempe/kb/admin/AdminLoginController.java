package io.github.dkruempe.kb.admin;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

/** GET endpoints for the form-login page. */
@Controller
@ConditionalOnProperty(name = "kb.admin.enabled", havingValue = "true")
public class AdminLoginController {

    @GetMapping(value = "/admin/login", produces = "text/html;charset=UTF-8")
    @ResponseBody
    public String login(@RequestParam(required = false) String error,
            @RequestParam(required = false) String logout, CsrfToken csrfToken) {
        return AdminLoginPageRenderer.render(csrfToken.getToken(),
                error != null, logout != null);
    }
}
