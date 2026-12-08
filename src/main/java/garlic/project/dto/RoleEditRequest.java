package garlic.project.dto;

public record RoleEditRequest(String key, String label, Boolean forAll, Boolean active) {
}
