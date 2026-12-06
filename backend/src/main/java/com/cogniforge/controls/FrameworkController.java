package com.cogniforge.controls;

import com.cogniforge.controls.FrameworkService.FrameworkInput;
import com.cogniforge.controls.FrameworkService.FrameworkSummary;
import com.cogniforge.controls.FrameworkService.RequirementInput;
import com.cogniforge.controls.FrameworkService.RequirementView;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.List;
import java.util.Map;

// Reads: any signed-in user. Writes: the compliance writers (same as AssessmentController),
// and only on custom frameworks; the service refuses changes to built-in ones.
@RestController
@RequestMapping("/api/frameworks")
public class FrameworkController {

    static final String WRITERS = "hasAnyRole('SECURITY_MANAGER','SECURITY_OFFICER','INTERNAL_ASSESSOR')";

    private final FrameworkService service;

    public FrameworkController(FrameworkService service) {
        this.service = service;
    }

    @GetMapping
    public List<FrameworkSummary> list(@RequestParam(defaultValue = "false") boolean includeArchived) {
        return service.listFrameworks(includeArchived);
    }

    @GetMapping("/{code}")
    public FrameworkSummary get(@PathVariable String code) {
        return service.get(code);
    }

    @GetMapping("/{code}/requirements")
    public List<RequirementView> requirements(@PathVariable String code) {
        return service.listRequirements(code);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(WRITERS)
    public FrameworkSummary create(@RequestBody FrameworkInput input, Authentication auth) {
        return service.create(input, auth.getName());
    }

    @PutMapping("/{code}")
    @PreAuthorize(WRITERS)
    public FrameworkSummary update(@PathVariable String code, @RequestBody FrameworkInput input) {
        return service.update(code, input);
    }

    @PostMapping("/{code}/archive")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize(WRITERS)
    public void archive(@PathVariable String code) {
        service.archive(code);
    }

    @PostMapping("/{code}/requirements")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(WRITERS)
    public RequirementView addRequirement(@PathVariable String code, @RequestBody RequirementInput input) {
        return service.addRequirement(code, input);
    }

    @PostMapping(path = "/{code}/requirements/import", consumes = "multipart/form-data")
    @PreAuthorize(WRITERS)
    public Map<String, Integer> importCsv(@PathVariable String code, @RequestParam("file") MultipartFile file) {
        if (file.getSize() > FrameworkService.MAX_CSV_BYTES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The file is larger than 256 KB.");
        }
        try {
            return Map.of("imported", service.importCsv(code, file.getBytes()));
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The file could not be read.");
        }
    }
}
