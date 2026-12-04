package com.cogniforge.dashboard;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// Any signed-in user may read readiness. SecurityConfig already requires authentication.
@RestController
@RequestMapping("/api/dashboard")
public class ReadinessController {

    private final ReadinessService service;

    public ReadinessController(ReadinessService service) {
        this.service = service;
    }

    @GetMapping("/readiness/{framework}")
    public ReadinessService.Readiness readiness(@PathVariable String framework) {
        return service.forFramework(framework);
    }
}
