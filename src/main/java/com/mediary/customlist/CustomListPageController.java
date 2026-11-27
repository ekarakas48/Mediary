package com.mediary.customlist;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class CustomListPageController {

    @GetMapping("/lists")
    public String customListsPage() {
        return "lists";
    }
}
