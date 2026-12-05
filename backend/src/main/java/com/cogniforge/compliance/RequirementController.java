package com.cogniforge.compliance;

import com.cogniforge.compliance.RequirementService.RequirementDetail;
import com.cogniforge.compliance.RequirementService.RequirementStatusView;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

// Any signed-in user may read requirement status. SecurityConfig already requires authentication.
@RestController
@RequestMapping("/api/requirements")
public class RequirementController {

    private final RequirementService service;

    public RequirementController(RequirementService service) {
        this.service = service;
    }

    @GetMapping
    public List<RequirementStatusView> list(@RequestParam String framework) {
        return service.list(framework);
    }

    @GetMapping("/{id}")
    public RequirementDetail get(@PathVariable long id) {
        return service.get(id);
    }
}
