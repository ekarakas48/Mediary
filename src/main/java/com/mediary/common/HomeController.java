package com.mediary.common;

import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;

@Controller
public class HomeController {
    @GetMapping("/")
    public String home(@RequestAttribute("_csrf") CsrfToken csrfToken) {
        // Resolve the deferred token before Thymeleaf can flush the response.
        csrfToken.getToken();
        return "index";
    }
}
