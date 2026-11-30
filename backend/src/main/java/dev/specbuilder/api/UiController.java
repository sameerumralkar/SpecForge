package dev.specbuilder.api;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Serves the UI's pages when the built frontend is packaged in the jar: the browser's routes
 * (/, /projects/..., /guide/..., /reports/..., /capability-map/...) all load index.html, and the UI's router takes it from there.
 */
@Controller
public class UiController {

    @GetMapping({"/", "/projects", "/projects/**", "/guide", "/guide/**", "/reports", "/reports/**", "/capability-map", "/capability-map/**"})
    public String index() {
        return "forward:/index.html";
    }
}
