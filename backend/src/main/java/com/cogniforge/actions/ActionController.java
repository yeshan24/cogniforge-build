package com.cogniforge.actions;

import com.cogniforge.common.Paging;
import com.cogniforge.actions.ActionService.ActionDetail;
import com.cogniforge.actions.ActionService.ActionView;
import com.cogniforge.compliance.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

// Reads: any signed-in user. Writes: Security Manager, Security Officer.
@RestController
@RequestMapping("/api/actions")
public class ActionController {

    private static final String WRITERS = "hasAnyRole('SECURITY_MANAGER','SECURITY_OFFICER')";

    public record CreateActionRequest(
            @NotNull Long gapId,
            @NotBlank @Size(max = 150) String title,
            @Size(max = 500) String description,
            Long assigneeId,
            @NotNull LocalDate dueDate) {}

    public record StatusRequest(@NotBlank String status) {}

    private final ActionService service;
    private final CurrentUser currentUser;

    public ActionController(ActionService service, CurrentUser currentUser) {
        this.service = service;
        this.currentUser = currentUser;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(WRITERS)
    public Map<String, Long> create(@Valid @RequestBody CreateActionRequest r) {
        long id = service.create(r.gapId(), r.title(), r.description(),
                r.assigneeId(), r.dueDate(), currentUser.id());
        return Map.of("id", id);
    }

    @GetMapping(params = "gapId")
    public List<ActionView> forGap(@RequestParam long gapId) {
        return service.forGap(gapId);
    }

    // All actions; mine=true keeps only those assigned to the signed-in user.
    @GetMapping
    public List<ActionDetail> list(@RequestParam(defaultValue = "false") boolean mine,
                                   @RequestParam(required = false) Integer limit,
                                   @RequestParam(required = false) Integer offset) {
        return service.list(mine ? currentUser.id() : null, Paging.of(limit, offset));
    }

    @GetMapping("/{id}")
    public ActionDetail get(@PathVariable long id) {
        return service.get(id);
    }

    @PutMapping("/{id}/status")
    @PreAuthorize(WRITERS)
    public void updateStatus(@PathVariable long id, @Valid @RequestBody StatusRequest r) {
        service.updateStatus(id, r.status());
    }
}
