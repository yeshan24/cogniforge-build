package com.cogniforge.evidence;

import com.cogniforge.common.Paging;
import com.cogniforge.evidence.EvidenceService.EvidenceDetail;
import com.cogniforge.evidence.EvidenceService.EvidenceSummary;
import com.cogniforge.evidence.EvidenceService.EvidenceView;
import com.cogniforge.evidence.EvidenceService.FileDownload;
import com.cogniforge.compliance.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

// Reads and downloads: any signed-in user. Submitting and files: Security Manager or Officer.
// Reviewing: Internal Assessor or Security Manager.
@RestController
@RequestMapping("/api/evidence")
public class EvidenceController {

    private static final String WRITERS = "hasAnyRole('SECURITY_MANAGER','SECURITY_OFFICER')";

    public record SubmitEvidenceRequest(
            @NotNull Long controlId,
            @NotBlank @Size(max = 150) String title,
            @NotBlank String evidenceType,
            @NotNull LocalDate collectedOn,
            @NotNull LocalDate validUntil,
            Long policyId,
            @Size(max = 1000) String notes) {}

    public record ReviewRequest(
            @NotBlank String decision,
            @Size(max = 255) String comment) {}

    private final EvidenceService service;
    private final CurrentUser currentUser;

    public EvidenceController(EvidenceService service, CurrentUser currentUser) {
        this.service = service;
        this.currentUser = currentUser;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(WRITERS)
    public Map<String, Long> submit(@Valid @RequestBody SubmitEvidenceRequest r) {
        long id = service.submit(new EvidenceService.NewEvidence(r.controlId(), r.title(), r.evidenceType(),
                r.collectedOn(), r.validUntil(), r.policyId(), r.notes()), currentUser.id());
        return Map.of("id", id);
    }

    @GetMapping
    public List<EvidenceSummary> list(@RequestParam(required = false) Integer limit,
                                      @RequestParam(required = false) Integer offset) {
        return service.list(Paging.of(limit, offset));
    }

    @GetMapping("/{id}")
    public EvidenceDetail detail(@PathVariable long id) {
        return service.detail(id, currentUser.id());
    }

    @PostMapping(path = "/{id}/file", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(WRITERS)
    public void uploadFile(@PathVariable long id, @RequestParam("file") MultipartFile file) {
        service.attachFile(id, file);
    }

    // Always an attachment, with the content type chosen by the server from the file's checked type.
    @GetMapping("/{id}/file")
    public ResponseEntity<Resource> downloadFile(@PathVariable long id) {
        FileDownload f = service.file(id);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(f.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(f.fileName(), StandardCharsets.UTF_8).build().toString())
                .body(f.resource());
    }

    @PutMapping("/{id}/review")
    @PreAuthorize("hasAnyRole('INTERNAL_ASSESSOR','SECURITY_MANAGER')")
    public void review(@PathVariable long id, @Valid @RequestBody ReviewRequest r) {
        service.review(id, r.decision(), r.comment(), currentUser.id());
    }

    @GetMapping("/control/{controlId}")
    public List<EvidenceView> forControl(@PathVariable long controlId) {
        return service.forControl(controlId);
    }

    @GetMapping("/supported-count")
    public Map<String, Integer> supportedCount() {
        return Map.of("supportedControls", service.supportedControlCount());
    }
}
