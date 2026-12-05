package com.cogniforge.controls;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class ControlDtos {
    private ControlDtos() {}

    static final String FREQUENCIES = "MONTHLY|QUARTERLY|SEMI_ANNUALLY|ANNUALLY";

    public record CreateControlRequest(
            @NotBlank @Pattern(regexp = "^[A-Z]{2,5}-[A-Z0-9]{3,8}$") String code,
            @NotBlank @Size(max = 150) String name,
            @NotBlank @Pattern(regexp = "ORGANIZATIONAL|PEOPLE|PHYSICAL|TECHNOLOGICAL") String category,
            @Pattern(regexp = "PLANNED|EFFECTIVE|NEEDS_REVIEW|INEFFECTIVE") String status,
            Long ownerId,
            @Size(max = 1000) String description,
            @Pattern(regexp = FREQUENCIES) String testFrequency) {}

    public record UpdateControlRequest(
            @NotBlank @Size(max = 150) String name,
            @NotBlank @Pattern(regexp = "ORGANIZATIONAL|PEOPLE|PHYSICAL|TECHNOLOGICAL") String category,
            @NotBlank @Pattern(regexp = "PLANNED|EFFECTIVE|NEEDS_REVIEW|INEFFECTIVE") String status,
            Long ownerId,
            @Size(max = 1000) String description,
            @Pattern(regexp = FREQUENCIES) String testFrequency) {}

    // Counts let the list show "REQS" and "EVIDENCE 2/3" without one request per row.
    public record ControlView(long id, String code, String name, String category, String status,
                              Long ownerId, String ownerName, String description, String testFrequency,
                              int requirementCount, int evidenceApproved, int evidenceTotal) {}

    public record MappingCell(long controlId, long requirementId) {}
}
