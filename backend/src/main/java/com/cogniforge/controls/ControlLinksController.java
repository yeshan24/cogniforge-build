package com.cogniforge.controls;

import com.cogniforge.controls.ControlLinksService.ControlLinks;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

// Reads: any signed-in user. Changing policy links: Security Manager and Security Officer.
@RestController
@RequestMapping("/api/controls/{controlId}")
public class ControlLinksController {

    public record ReplacePoliciesRequest(@NotNull @Size(max = 50) List<@NotNull Long> policyIds) {}

    private final ControlLinksService service;

    public ControlLinksController(ControlLinksService service) {
        this.service = service;
    }

    @GetMapping("/links")
    public ControlLinks links(@PathVariable long controlId) {
        return service.links(controlId);
    }

    @PutMapping("/policies")
    @PreAuthorize("hasAnyRole('SECURITY_MANAGER','SECURITY_OFFICER')")
    public ControlLinks replacePolicies(@PathVariable long controlId,
                                        @Valid @RequestBody ReplacePoliciesRequest request) {
        return service.replacePolicies(controlId, request.policyIds());
    }
}
