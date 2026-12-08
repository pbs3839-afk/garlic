package garlic.project.dto;

public record KindEditRequest(String key, String label, Boolean needsApproval, Boolean needsReason, Boolean active) {
}
