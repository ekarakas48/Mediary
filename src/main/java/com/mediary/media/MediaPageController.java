package com.mediary.media;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@Controller
public class MediaPageController {

    @GetMapping("/media/{mediaId}")
    public String mediaDetailPage(@PathVariable("mediaId") Long mediaId, Model model) {
        model.addAttribute("mediaId", mediaId);
        return "media-detail";
    }
}
