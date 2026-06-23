package com.yourcompany.niftycapture.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class DashboardPageController {

    @GetMapping({"/dashboard", "/dashboard/", "/ui", "/ui/"})
    public String dashboard() {
        return "forward:/index.html";
    }
}
